package com.hy.mipaycard.Utils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static com.hy.mipaycard.Utils.cmdUtil.quote;

/** The only privileged filesystem interface. All production roots are fixed in Target. */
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
    public CacheAccess(cmdUtil shell, Target target) throws IOException {
        this(shell, target.anchor, target.directory);
    }
    CacheAccess(cmdUtil shell, String anchor, String relative) throws IOException {
        this.shell = shell;
        try (InputStream in = CacheAccess.class.getResourceAsStream("/com/hy/mipaycard/Utils/cache.sh")) {
            if (in == null) throw new CardCache.Problem("缺少缓存操作资源");
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) data.write(buffer, 0, n);
            commands = data.toString("UTF-8") + "\nenter " + quote(anchor) + " " + quote(relative) + "\n";
        }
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
        cmdUtil.Result result = shell.run(commands + operation, input, limit);
        if (result.exitCode == 0) return result;
        String reason;
        switch (result.exitCode) {
            case 40: reason = "缓存目录存在但无法读取"; break;
            case 41: reason = "卡面缓存目录不存在"; break;
            case 42: reason = "缓存目录无法访问或枚举"; break;
            case 43: reason = "空文件或超过 16 MiB"; break;
            case 44: reason = "缓存文件读取失败"; break;
            case 45: reason = "卡面已被其他操作更新，请重新读取"; break;
            case 46: reason = "缓存路径已变化或文件类型不安全"; break;
            case 47: reason = "写入失败，无法完成暂存、权限保留或原子替换"; break;
            case 48: reason = "写入后的图片校验失败"; break;
            default: reason = "SU 子命令执行失败";
        }
        String error = result.stderr.toLowerCase(java.util.Locale.ROOT);
        if (error.contains("permission denied") || error.contains("operation not permitted")) reason += "，系统拒绝访问";
        else if (error.contains("read-only file system")) reason += "，文件系统为只读";
        else if (error.contains("no space left")) reason += "，目标空间不足";
        else if (error.contains("not found")) reason += "，路径或系统命令不可用";
        throw new cmdUtil.Failure(reason, result.exitCode, shell.path());
    }
}
