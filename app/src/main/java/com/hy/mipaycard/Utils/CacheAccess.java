package com.hy.mipaycard.Utils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.hy.mipaycard.Utils.cmdUtil.quote;

/** The privileged filesystem interface. Select one enumerable directory before any image operations. */
public final class CacheAccess {
    public enum Target {
        TRANSIT("小米智能卡", "com.miui.tsmclient", "/data/data", "com.miui.tsmclient/cache/image_manager_disk_cache"),
        WALLET("小米钱包", "com.mipay.wallet", "/data/data", "com.mipay.wallet/cache/image_manager_disk_cache"),
        ONEPLUS("一加钱包", "com.finshell.wallet", "/storage/self/primary", "Android/data/com.finshell.wallet/files/Finshell/Wallet/DownloadPics");

        public final String title, pkg, anchor, directory;
        Target(String title, String pkg, String anchor, String directory) {
            this.title = title;
            this.pkg = pkg;
            this.anchor = anchor;
            this.directory = directory;
        }
        public static Target forMode(int mode) {
            if (mode == 3) return ONEPLUS;
            return mode < 0 ? WALLET : TRANSIT;
        }
    }

    final cmdUtil shell;
    private final String commands;
    private final List<CacheLocation> locations;
    private final boolean allowMountMaster;
    private final StringBuilder attempts = new StringBuilder();
    private CacheLocation selected;
    private cmdUtil.Mode selectedMode;
    private String directoryId;

    CacheAccess(cmdUtil shell, String anchor, String relative) throws IOException {
        this(shell, Collections.singletonList(new CacheLocation(anchor, relative)), false);
    }

    CacheAccess(cmdUtil shell, List<CacheLocation> locations, boolean allowMountMaster) throws IOException {
        this.shell = shell;
        this.locations = locations;
        this.allowMountMaster = allowMountMaster;
        try (InputStream in = CacheAccess.class.getResourceAsStream("/com/hy/mipaycard/Utils/cache.sh")) {
            if (in == null) throw new CardCache.Problem("缺少缓存操作资源");
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) data.write(buffer, 0, n);
            commands = data.toString("UTF-8") + "\n";
        }
    }

    String report() { return attempts.toString(); }

    private static String enter(CacheLocation location) {
        return "enter " + quote(location.anchor) + " " + quote(location.relative) + "\n";
    }

    private static String marker(String stderr, String prefix) {
        for (String line : stderr.split("\n")) if (line.startsWith(prefix)) return line.substring(prefix.length());
        return "";
    }

    private static String view(cmdUtil.Result result) {
        switch (marker(result.stderr, "MIPAY_VIEW=")) {
            case "same": return "与系统挂载视图相同";
            case "different": return "与系统挂载视图不同";
            default: return "挂载视图标识不可读";
        }
    }

    private void select() throws cmdUtil.Failure {
        if (selected != null) return;
        attempts.setLength(0);
        cmdUtil.Failure best = null;
        int bestEvidence = -1;
        for (cmdUtil.Mode mode : cmdUtil.Mode.values()) {
            if (mode == cmdUtil.Mode.MOUNT_MASTER && !allowMountMaster) break;
            try {
                shell.verify(mode);
            } catch (cmdUtil.Failure e) {
                attempts.append("\n").append(mode.label).append(" · ").append(CardCache.detail(e));
                if (best == null) throw e;
                throw new cmdUtil.Failure("默认 SU 检查结果：" + best.getMessage() + "（" + best.exitCode
                        + "）。" + e.getMessage(), e.exitCode, e.su);
            }
            if (mode == cmdUtil.Mode.MOUNT_MASTER)
                attempts.append("\nsu -M -c 'id -u' → 0（退出码 0）");
            for (CacheLocation location : locations) {
                attempts.append("\n").append(mode.label).append(" · ").append(location.path());
                cmdUtil.Result result = shell.run(mode, commands + "mount_view\n" + enter(location)
                        + "probe_directory", null, 128);
                attempts.append("\n  ").append(view(result)).append("，");
                if (result.exitCode == 0) {
                    String id = result.text().trim();
                    if (!id.matches("[0-9]+:[0-9]+"))
                        throw new cmdUtil.Failure("无法校验缓存目录的设备号和 inode", 0, shell.path());
                    attempts.append("可枚举（退出码 0），已选用");
                    selected = location;
                    selectedMode = mode;
                    directoryId = id;
                    return;
                }
                cmdUtil.Failure failed = failure(result, location);
                attempts.append(CardCache.detail(failed));
                String step = marker(result.stderr, "MIPAY_STEP=");
                if ((result.exitCode != 40 && result.exitCode != 41 && result.exitCode != 42)
                        || !step.matches("[0-9]{1,2}")) throw failed;
                // Prefer a concrete access error, then the deepest tested component.
                int evidence = Integer.parseInt(step);
                if (result.exitCode == 40) evidence += 200;
                if (result.exitCode == 42) evidence += 100;
                if (evidence >= bestEvidence) {
                    best = failed;
                    bestEvidence = evidence;
                }
            }
        }
        if (best == null) throw new cmdUtil.Failure("没有可检查的卡面缓存路径", null, shell.path());
        throw best;
    }

    List<String> list() throws IOException {
        byte[] records = checked("entries", null, cmdUtil.TEXT_LIMIT).stdout;
        List<String> names = new ArrayList<>();
        int start = 0;
        for (int end = 0; end < records.length; end++) {
            if (records[end] != 0) continue;
            try {
                String record = StandardCharsets.UTF_8.newDecoder()
                        .decode(ByteBuffer.wrap(records, start, end - start)).toString();
                if (!record.startsWith("./") || !validName(record.substring(2)))
                    throw new IOException("SU 返回了无效的目录记录");
                names.add(record.substring(2));
            } catch (CharacterCodingException ignored) {
                // Android String cannot round-trip this entry. Never open a substituted name.
            }
            start = end + 1;
        }
        if (start != records.length) throw new IOException("SU 目录记录不完整");
        return names;
    }

    static boolean validName(String name) {
        return name.endsWith(".0") && name.indexOf('/') < 0 && name.indexOf(0) < 0;
    }

    static String arg(String name) throws IOException {
        if (!validName(name)) throw new CardCache.Problem("无效的缓存文件名");
        return quote(name);
    }

    byte[] read(String name) throws IOException {
        return checked("read_image " + arg(name), null, cmdUtil.IMAGE_LIMIT).stdout;
    }

    String fingerprint(String name) throws IOException {
        String signature = checked("fingerprint " + arg(name), null, 128).text();
        if (!validSignature(signature)) throw new CardCache.Problem("未能校验图片摘要与权限");
        return signature;
    }
    static boolean validSignature(String signature) {
        return signature.matches("[0-9a-f]{64}:[0-7]{1,4}");
    }
    void install(String name, String before, String after, byte[] image) throws IOException {
        if (!validSignature(before) || !validSignature(after)) throw new CardCache.Problem("无效的备份校验记录");
        checked("install_image " + arg(name) + " " + quote(before) + " " + quote(after), image, 256);
    }

    void evict(String name, String expected) throws IOException {
        if (!validSignature(expected)) throw new CardCache.Problem("图片摘要无效");
        checked("evict_image " + arg(name) + " " + quote(expected), null, 256);
    }

    private cmdUtil.Result checked(String operation, byte[] input, int limit) throws cmdUtil.Failure {
        select();
        // An accepted mode can still yield a different view on the next SU invocation.
        // Reject a changed directory before reading, writing or replaying a journal there.
        String script = commands + enter(selected) + "require_directory " + quote(directoryId) + "\n" + operation;
        cmdUtil.Result result = shell.run(selectedMode, script, input, limit);
        if (result.exitCode == 0) return result;
        throw failure(result, selected);
    }

    private cmdUtil.Failure failure(cmdUtil.Result result, CacheLocation location) {
        String reason;
        switch (result.exitCode) {
            case 40: reason = "缓存目录存在但无法读取"; break;
            case 41: reason = "当前 SU 视图找不到路径"; break;
            case 42: reason = "系统拒绝访问或无法进入路径"; break;
            case 43: reason = "空文件或超过 16 MiB"; break;
            case 44: reason = "缓存文件读取失败"; break;
            case 45: reason = "卡面已被其他操作更新，请重新读取"; break;
            case 46: reason = "缓存路径已变化或文件类型不安全"; break;
            case 47: reason = "写入失败，无法完成暂存、权限保留或原子替换"; break;
            case 48: reason = "写入后的图片校验失败"; break;
            case 49: reason = "系统未能确定路径状态"; break;
            default: reason = "SU 子命令执行失败";
        }
        String step = marker(result.stderr, "MIPAY_STEP=");
        if (step.matches("[0-9]{1,2}")) reason += "：" + location.component(Integer.parseInt(step));
        String error = result.stderr.toLowerCase(java.util.Locale.ROOT);
        if (error.contains("permission denied") || error.contains("operation not permitted")) reason += "，系统拒绝访问";
        else if (error.contains("read-only file system")) reason += "，文件系统为只读";
        else if (error.contains("no space left")) reason += "，目标空间不足";
        else if (error.contains("not found")) reason += "，路径或系统命令不可用";
        return new cmdUtil.Failure(reason, result.exitCode, shell.path());
    }
}
