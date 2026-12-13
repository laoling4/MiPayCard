package com.hy.mipaycard.Utils;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One non-interactive su process per operation. Binary stdout is never mixed with diagnostics. */
public final class cmdUtil {
    public static final int IMAGE_LIMIT = 16 * 1024 * 1024;
    static final int TEXT_LIMIT = 1024 * 1024;
    private final List<String> candidates;
    private final long timeoutMs;
    private String executable;
    private boolean masterVerified;

    enum Mode {
        DEFAULT("默认 SU"), MOUNT_MASTER("su -M");
        final String label;
        Mode(String label) { this.label = label; }
    }

    public cmdUtil() {
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        paths.add("/system/bin/su");
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(":")) {
                if (dir.startsWith("/")) paths.add(new File(dir, "su").getAbsolutePath());
            }
        }
        paths.add("/system/xbin/su");
        candidates = new ArrayList<>(paths);
        timeoutMs = 20000;
    }

    cmdUtil(List<String> candidates, long timeoutMs) {
        this.candidates = candidates;
        this.timeoutMs = timeoutMs;
    }

    public static class Failure extends IOException {
        public final Integer exitCode;
        public final String su;
        Failure(String reason, Integer exitCode, String su) {
            super(reason);
            this.exitCode = exitCode;
            this.su = su;
        }
    }

    static final class Result {
        final int exitCode;
        final byte[] stdout;
        final String stderr;
        Result(int code, byte[] out, byte[] err) {
            exitCode = code;
            stdout = out;
            stderr = new String(err, StandardCharsets.UTF_8);
        }
        String text() { return new String(stdout, StandardCharsets.UTF_8); }
    }

    public String authorize() throws Failure {
        executable = null;
        masterVerified = false;
        for (String path : candidates) {
            Result result;
            try {
                result = execute(path, Mode.DEFAULT, "id -u", null, 4096);
            } catch (LaunchFailure missing) {
                continue;
            }
            String uid = result.text().trim();
            if (result.exitCode == 0 && uid.equals("0")) {
                executable = path;
                return path;
            }
            String error = result.stderr.toLowerCase(Locale.ROOT);
            if (result.exitCode == 0 && uid.matches("[0-9]{1,10}"))
                throw new Failure("Root 未授权，id -u 返回 " + uid, 0, path);
            boolean denied = ((result.exitCode == 1 || result.exitCode == 255) && error.trim().isEmpty())
                    || error.contains("denied") || error.contains("not allowed") || error.contains("refused")
                    || error.contains("not permitted") || error.contains("unauthorized");
            throw new Failure(denied ? "Root 未授权或未取得 UID 0" : "SU 验证命令执行异常", result.exitCode, path);
        }
        throw new Failure("SU 不可用，未能启动可执行文件", null, null);
    }

    void verify(Mode mode) throws Failure {
        if (executable == null) authorize();
        if (mode == Mode.DEFAULT || masterVerified) return;
        try {
            Result id = execute(executable, mode, "id -u", null, 4096);
            if (id.exitCode != 0) {
                String error = id.stderr.toLowerCase(Locale.ROOT);
                if (error.contains("unknown option") || error.contains("invalid option")
                        || error.contains("unrecognized option"))
                    throw new Failure("当前 SU 不支持 -M 选项", id.exitCode, executable);
                throw new Failure("su -M 验证命令未成功，无法使用该模式", id.exitCode, executable);
            }
            if (!id.text().trim().equals("0"))
                throw new Failure("su -M 未验证到 UID 0", id.exitCode, executable);
            masterVerified = true;
        } catch (LaunchFailure e) {
            throw new Failure("su -M 无法启动", null, executable);
        }
    }

    Result run(String script, byte[] input, int maxOutput) throws Failure {
        return run(Mode.DEFAULT, script, input, maxOutput);
    }

    Result run(Mode mode, String script, byte[] input, int maxOutput) throws Failure {
        verify(mode);
        try {
            Result result = execute(executable, mode, script, input, maxOutput);
            if (result.exitCode == 1 || result.exitCode == 255) {
                authorize();
                verify(mode);
            }
            return result;
        } catch (LaunchFailure e) {
            throw new Failure("SU 进程无法启动", null, executable);
        }
    }

    String path() { return executable; }

    static String quote(String name) { return "'" + name.replace("'", "'\\''") + "'"; }

    private static final class LaunchFailure extends IOException {}

    private Result execute(String path, Mode mode, String script, byte[] input, int limit) throws Failure, LaunchFailure {
        Process process;
        try {
            ProcessBuilder builder = mode == Mode.DEFAULT ? new ProcessBuilder(path, "-c", script)
                    : new ProcessBuilder(path, "-M", "-c", script);
            process = builder.start();
        } catch (IOException | SecurityException e) {
            throw new LaunchFailure();
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        FutureTask<byte[]> stdout = start(() -> drain(process.getInputStream(), limit, true));
        FutureTask<byte[]> stderr = start(() -> drain(process.getErrorStream(), 8192, false));
        FutureTask<Void> stdin = start(() -> {
            try (OutputStream out = process.getOutputStream()) {
                if (input != null) out.write(input);
            }
            return null;
        });
        FutureTask<Integer> status = start(process::waitFor);
        Integer code = null;
        boolean completed = false;
        try {
            code = await(status, deadline);
            byte[] out = await(stdout, deadline);
            byte[] err = await(stderr, deadline);
            // A rejected command may deliberately close stdin. Preserve its real exit status.
            if (code == 0) await(stdin, deadline);
            completed = true;
            return new Result(code, out, err);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure("SU 命令已中断", code, path);
        } catch (TimeoutException e) {
            throw new Failure("SU 命令超时", code, path);
        } catch (ExecutionException e) {
            throw new Failure("SU 数据流读写失败或超过大小限制", code, path);
        } finally {
            if (!completed) {
                process.destroy();
                try {
                    // API 19–25 lack Process.destroyForcibly().
                    Process.class.getMethod("destroyForcibly").invoke(process);
                } catch (ReflectiveOperationException ignored) { }
            }
            // A descendant may still hold a pipe. Never wait on that pipe in the caller.
            start(() -> {
                close(process.getOutputStream());
                close(process.getInputStream());
                close(process.getErrorStream());
                return null;
            });
        }
    }

    private static <T> FutureTask<T> start(Callable<T> work) {
        FutureTask<T> task = new FutureTask<>(work);
        Thread thread = new Thread(task, "MiPayCard-su");
        thread.setDaemon(true);
        thread.start();
        return task;
    }

    private static <T> T await(FutureTask<T> task, long deadline)
            throws InterruptedException, TimeoutException, ExecutionException {
        return task.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
    }

    private static byte[] drain(InputStream pipe, int limit, boolean rejectOverflow) throws IOException {
        try (InputStream in = pipe) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            boolean overflow = false;
            int count;
            while ((count = in.read(buffer)) != -1) {
                int keep = Math.min(count, limit - bytes.size());
                bytes.write(buffer, 0, keep);
                overflow |= keep < count;
            }
            if (overflow && rejectOverflow) throw new IOException("output limit");
            return bytes.toByteArray();
        }
    }

    private static void close(Closeable stream) {
        try { stream.close(); } catch (IOException ignored) { }
    }
}
