package com.hy.mipaycard.Utils;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.appcompat.app.AlertDialog;
import com.hy.mipaycard.BuildConfig;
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
        return report(c, new cmdUtil());
    }

    static String report(Context c, cmdUtil shell) {
        StringBuilder out = new StringBuilder("MiPayCard KSU Edition ").append(BuildConfig.VERSION_NAME)
                .append("\nAndroid ").append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT)
                .append("\nAndroid 用户 ").append(CacheLocation.currentUser());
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
            out.append("\n\n").append(target.title).append(" ").append(version(c, target.pkg));
            if (!granted) {
                out.append("\n").append(CacheLocation.forTarget(c, target).get(0).path())
                    .append("\n目录存在及访问、有效数、图片复制读取：未检查");
                continue;
            }
            CardCache cache = null;
            try {
                cache = CardIO.cache(c, target, shell);
                try (CardCache.Scan scan = cache.inspect()) {
                    out.append(cache.access.report()).append("\n").append(scan.summary());
                    if (scan.lastFailure != null) out.append("\n").append(CardCache.detail(scan.lastFailure));
                }
            } catch (IOException e) {
                if (cache != null) out.append(cache.access.report());
                out.append("\n本次检查：").append(CardCache.detail(e)).append("\n有效数、图片复制读取：未完成");
            }
        }
        SharedPreferences prefs = c.getSharedPreferences("card-diagnostic", 0);
        String failure = prefs.getString("failure", null);
        if (failure == null) return out.append("\n\n最近一次操作失败：暂无").toString();
        return out.append("\n\n最近一次操作失败（").append(prefs.getString("failureVersion", "升级前记录"))
                .append("）：").append(failure).toString();
    }

    private static String version(Context c, String pkg) {
        try { return c.getPackageManager().getPackageInfo(pkg, 0).versionName; }
        catch (PackageManager.NameNotFoundException | SecurityException e) { return "未安装或不可见"; }
    }
}
