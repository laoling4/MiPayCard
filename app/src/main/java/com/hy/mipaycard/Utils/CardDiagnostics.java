package com.hy.mipaycard.Utils;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.appcompat.app.AlertDialog;
import com.hy.mipaycard.MainUtils;
import java.io.IOException;

public final class CardDiagnostics {
    public static void show(Activity a) {
        CardIO.message(a, "正在检查 Root 与图片缓存");
        CardIO.task(a, () -> report(a), text -> new AlertDialog.Builder(a)
                .setTitle("卡面诊断").setMessage(text)
                .setPositiveButton("复制报告", (dialog, which) -> MainUtils.copyToClipboard(a, text))
                .setNegativeButton("关闭", null).show(), text -> CardIO.message(a, text));
    }

    static String report(Context c) {
        StringBuilder out = new StringBuilder("MiPayCard KSU Edition 1.3.4-KSU\nAndroid ")
                .append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT);
        cmdUtil shell = new cmdUtil();
        boolean granted = false;
        try {
            String path = shell.authorize();
            granted = true;
            out.append("\nRoot 已授权\nSU 路径 ").append(path).append("\nid -u → 0（退出码 0）");
        } catch (cmdUtil.Failure e) {
            out.append("\nRoot 验证：").append(CardIO.record(c, e))
                    .append("\nSU 路径 ").append(e.su == null ? "未找到可启动的 SU" : e.su);
        }
        for (CacheAccess.Target target : CacheAccess.Target.values()) {
            if (target == CacheAccess.Target.ONEPLUS && CardIO.target(c) != target) continue;
            out.append("\n\n").append(target.title).append(" ").append(version(c, target.pkg))
                    .append("\n").append(target.anchor).append('/').append(target.directory);
            if (!granted) {
                out.append("\n目录存在及访问、有效数、图片复制读取：未检查");
                continue;
            }
            try (CardCache.Scan scan = CardIO.cache(c, target, shell).inspect()) {
                out.append("\n目录存在，可枚举\n").append(scan.summary());
                if (scan.lastFailure != null) out.append("\n").append(CardIO.detail(scan.lastFailure));
            } catch (IOException e) {
                Integer code = CardCache.code(e);
                if (Integer.valueOf(41).equals(code)) out.append("\n目录不存在");
                else if (Integer.valueOf(40).equals(code)) out.append("\n目录存在，无法访问");
                else out.append("\n目录状态未能完整检查");
                out.append("\n").append(CardIO.detail(e)).append("\n有效数、图片复制读取：未完成");
            }
        }
        return out.append("\n\n最近一次操作失败：")
                .append(c.getSharedPreferences("card-diagnostic", 0).getString("failure", "暂无")).toString();
    }

    private static String version(Context c, String pkg) {
        try { return c.getPackageManager().getPackageInfo(pkg, 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return "未安装或不可见"; }
    }
}
