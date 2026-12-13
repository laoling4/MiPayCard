package com.hy.mipaycard.Utils;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Used on the single card I/O worker. The journal and first originals survive process restarts. */
public final class CardCache {
    public static final class Problem extends IOException {
        public Problem(String reason) { super(reason); }
    }

    public interface ImageCheck { boolean valid(byte[] bytes); }

    public static final class Scan implements Closeable {
        public final List<File> images = new ArrayList<>();
        public int candidates, copied, invalid, failed;
        public IOException lastFailure;
        final File directory;
        Scan(File directory) { this.directory = directory; }
        public String summary() {
            return "候选 " + candidates + "，复制读取 " + copied + "，有效图片 " + images.size()
                    + "，无效 " + invalid + "，读取失败 " + failed;
        }
        @Override public void close() { removeTree(directory); }
    }

    final CacheAccess access;
    private final ImageCheck imageCheck;
    private final File state, previews, originals, pending, preparing;

    public CardCache(CacheAccess access, ImageCheck imageCheck, File state, File previews) {
        this.access = access;
        this.imageCheck = imageCheck;
        this.state = state;
        this.previews = previews;
        originals = new File(state, "originals");
        pending = new File(state, "pending");
        preparing = new File(state, "preparing");
    }

    public Scan scan() throws IOException {
        recover();
        return inspect();
    }

    /** Diagnostics must remain read-only even if an interrupted edit has a pending journal. */
    public Scan inspect() throws IOException {
        List<String> names = access.list();
        Collections.sort(names);
        privateDir(previews);
        File session = new File(previews, java.util.UUID.randomUUID().toString());
        privateDir(session);
        Scan scan = new Scan(session);
        boolean complete = false;
        try {
            scan.candidates = names.size();
            for (String name : names) {
                byte[] data;
                try {
                    data = access.read(name);
                } catch (cmdUtil.Failure e) {
                    if (Integer.valueOf(43).equals(e.exitCode)) {
                        scan.invalid++;
                    } else if (Integer.valueOf(44).equals(e.exitCode) || Integer.valueOf(46).equals(e.exitCode)) {
                        scan.failed++;
                        scan.lastFailure = e;
                    } else throw e;
                    continue;
                }
                scan.copied++;
                if (!imageCheck.valid(data)) {
                    scan.invalid++;
                    continue;
                }
                File preview = new File(session, name);
                writePrivate(preview, data, false);
                scan.images.add(preview);
            }
            complete = true;
            return scan;
        } finally {
            if (!complete) scan.close();
        }
    }

    public boolean hasOriginal(String name) {
        return original(name).isDirectory();
    }

    public void evictLegacy(String name) throws IOException {
        recover();
        if (hasOriginal(name)) throw new Problem("此图片已有备份，请从备份恢复");
        String current = access.fingerprint(name);
        byte[] data = access.read(name);
        checkHash(data, current);
        if (!imageCheck.valid(data)) throw new Problem("目标缓存不是可解码的图片");
        access.evict(name, current);
    }

    private File original(String name) {
        return new File(originals, hash(name.getBytes(StandardCharsets.UTF_8)));
    }

    private static final class Change {
        String name, before, after;
        Change(String name, String before, String after) {
            this.name = name;
            this.before = before;
            this.after = after;
        }
    }

    public void replace(List<String> names, byte[] data, boolean readOnly) throws IOException {
        if (!imageCheck.valid(data)) throw new Problem("选中的图片无法解码或超出大小限制");
        change(names, data, readOnly);
    }

    public void restore(List<String> names) throws IOException {
        change(names, null, false);
    }

    private void change(List<String> names, byte[] replacement, boolean readOnly) throws IOException {
        recover();
        if (names.isEmpty()) throw new Problem("没有可操作的卡面");
        privateDir(state);
        privateDir(originals);
        removeTree(preparing);
        privateDir(preparing);
        List<Change> changes = new ArrayList<>();
        try {
            // Snapshot and validate every member before allowing a write to any member.
            for (String name : names) {
                String before = access.fingerprint(name);
                byte[] current = access.read(name);
                checkHash(current, before);
                if (!imageCheck.valid(current)) throw new Problem("目标缓存不是可解码的图片");
                File first = original(name);
                String after;
                if (replacement == null) {
                    if (!first.isDirectory()) throw new Problem("此卡面没有本工具的原始备份");
                    after = readSignature(first);
                    byte[] saved = readFile(new File(first, "image"));
                    checkHash(saved, after);
                    if (!imageCheck.valid(saved)) throw new Problem("原始备份图片无效");
                } else {
                    if (!first.isDirectory()) saveOriginal(first, current, before);
                    String mode = before.substring(before.indexOf(':') + 1);
                    if (readOnly) mode = Integer.toOctalString(Integer.parseInt(mode, 8) & ~0222);
                    after = hash(replacement) + ":" + mode;
                }
                writePrivate(new File(preparing, "before-" + changes.size()), current, true);
                changes.add(new Change(name, before, after));
            }
            writeJournal(changes);
            move(preparing, pending);
            try {
                for (int i = 0; i < changes.size(); i++) {
                    Change c = changes.get(i);
                    writePrivate(new File(pending, "attempt-" + i), new byte[]{1}, true);
                    byte[] next = replacement != null ? replacement : readFile(new File(original(c.name), "image"));
                    access.install(c.name, c.before, c.after, next);
                }
                // Rename the journal away atomically before deleting its contents.
                finishJournal();
            } catch (IOException failure) {
                try {
                    recover();
                } catch (IOException recovery) {
                    String status = pending.exists() ? "；回退待重试：" : "；";
                    throw new cmdUtil.Failure(describe(failure) + status + describe(recovery),
                            code(failure), access.shell.path());
                }
                throw new cmdUtil.Failure(describe(failure) + "；已核对并回退本次更改", code(failure), access.shell.path());
            }
        } finally {
            removeTree(preparing);
        }
    }

    public void recover() throws IOException {
        removeTree(preparing);
        removeTree(new File(state, "completed"));
        removeTree(new File(state, "original.tmp"));
        if (!pending.exists()) return;
        List<Change> changes = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new FileInputStream(new File(pending, "journal")))) {
            int count = in.readInt();
            if (count <= 0 || count > 100000) throw new Problem("备份记录损坏");
            for (int i = 0; i < count; i++) {
                Change c = new Change(in.readUTF(), in.readUTF(), in.readUTF());
                if (!CacheAccess.validName(c.name) || !CacheAccess.validSignature(c.before)
                        || !CacheAccess.validSignature(c.after)) throw new Problem("备份记录无效");
                changes.add(c);
            }
        }
        IOException recoveryFailure = null;
        boolean externallyChanged = false;
        for (int i = changes.size() - 1; i >= 0; i--) {
            if (!new File(pending, "attempt-" + i).isFile()) continue;
            Change c = changes.get(i);
            try {
                String live = access.fingerprint(c.name);
                if (live.equals(c.before)) continue;
                if (!live.equals(c.after)) {
                    externallyChanged = true;
                    continue;
                }
                byte[] previous = readFile(new File(pending, "before-" + i));
                checkHash(previous, c.before);
                access.install(c.name, c.after, c.before, previous);
            } catch (IOException e) {
                // Independently recover the rest of an associated group.
                if (Integer.valueOf(46).equals(code(e)) || Integer.valueOf(45).equals(code(e))) {
                    externallyChanged = true;
                } else {
                    recoveryFailure = e;
                }
            }
        }
        if (recoveryFailure != null) throw recoveryFailure;
        if (externallyChanged) {
            File conflict = new File(state, "last-conflict");
            removeTree(conflict);
            move(pending, conflict);
            throw new cmdUtil.Failure("目标缓存已被其他操作更新，已保留现有版本和回退备份", 45, access.shell.path());
        }
        finishJournal();
    }

    private void finishJournal() throws IOException {
        File done = new File(state, "completed");
        removeTree(done);
        move(pending, done);
        removeTree(done);
    }

    private void saveOriginal(File first, byte[] bytes, String signature) throws IOException {
        File draft = new File(state, "original.tmp");
        removeTree(draft);
        privateDir(draft);
        writePrivate(new File(draft, "image"), bytes, true);
        writePrivate(new File(draft, "signature"), signature.getBytes(StandardCharsets.US_ASCII), true);
        move(draft, first);
    }

    private void writeJournal(List<Change> changes) throws IOException {
        File journal = new File(preparing, "journal");
        try (FileOutputStream file = new FileOutputStream(journal);
             DataOutputStream out = new DataOutputStream(file)) {
            privateMode(journal, false);
            out.writeInt(changes.size());
            for (Change c : changes) {
                out.writeUTF(c.name);
                out.writeUTF(c.before);
                out.writeUTF(c.after);
            }
            out.flush();
            file.getFD().sync();
        }
    }

    private static String readSignature(File original) throws IOException {
        String sig = new String(readFile(new File(original, "signature")), StandardCharsets.US_ASCII);
        if (!CacheAccess.validSignature(sig)) throw new Problem("原始备份记录损坏");
        return sig;
    }

    private static void checkHash(byte[] data, String signature) throws IOException {
        if (!signature.startsWith(hash(data) + ":")) throw new Problem("图片在操作中变化或备份校验失败");
    }

    static String hash(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(64);
            for (byte b : digest) {
                result.append(Character.forDigit((b >>> 4) & 15, 16));
                result.append(Character.forDigit(b & 15, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    public static byte[] readFile(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) { return readBounded(in); }
    }
    public static byte[] readBounded(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        int n;
        while ((n = in.read(chunk)) != -1) {
            if (out.size() + n > cmdUtil.IMAGE_LIMIT) throw new Problem("图片超过 16 MiB");
            out.write(chunk, 0, n);
        }
        return out.toByteArray();
    }

    public static void privateDir(File dir) throws IOException {
        if (dir.isDirectory()) return;
        mkdir(dir);
        privateMode(dir, true);
    }

    private static void privateMode(File file, boolean directory) throws IOException {
        if (!file.setReadable(false, false) || !file.setWritable(false, false)
                || !file.setExecutable(false, false) || !file.setReadable(true, true)
                || !file.setWritable(true, true) || (directory && !file.setExecutable(true, true))) {
            throw new Problem("无法设置应用私有文件权限");
        }
    }
    public static void writePrivate(File file, byte[] bytes, boolean sync) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            privateMode(file, false);
            out.write(bytes);
            if (sync) out.getFD().sync();
        }
    }

    public static void write(File file, byte[] bytes, boolean sync) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
            if (sync) out.getFD().sync();
        }
    }
    public static void mkdir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Problem("无法创建本地工作目录");
    }
    static void move(File from, File to) throws IOException {
        if (!from.renameTo(to)) throw new Problem("备份记录提交失败，请检查可用空间");
    }
    public static void removeTree(File file) {
        File[] contents = file.listFiles();
        if (contents != null) for (File child : contents) removeTree(child);
        file.delete();
    }

    static Integer code(Exception e) {
        return e instanceof cmdUtil.Failure ? ((cmdUtil.Failure)e).exitCode : null;
    }
    public static String detail(Exception e) {
        Integer code = code(e);
        return describe(e) + "（退出码 " + (code == null ? "无" : code) + "）";
    }
    public static String describe(Exception e) {
        if (e instanceof cmdUtil.Failure || e instanceof Problem) return e.getMessage();
        return "应用文件读写失败，请检查可用空间及图片访问权限";
    }
}
