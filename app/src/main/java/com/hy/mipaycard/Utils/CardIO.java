package com.hy.mipaycard.Utils;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.widget.Toast;

import com.hy.mipaycard.BuildConfig;
import com.hy.mipaycard.Config;
import com.hy.mipaycard.MainUtils;
import com.hy.mipaycard.R;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class CardIO {
    // All scans, journal recovery and edits are serialized. The idle worker exits.
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean cleaned;

    public interface Done<T> { void accept(T value); }
    public static void background(Runnable job) { IO.execute(job); }
    static boolean alive(Activity a) { return !a.isFinishing() && !a.isDestroyed(); }

    public static <T> void task(Activity a, Callable<T> work, Done<T> done, Done<String> error) {
        Context app = a.getApplicationContext();
        IO.execute(() -> {
            try {
                T result = work.call();
                MAIN.post(() -> {
                    if (alive(a)) done.accept(result);
                    else if (result instanceof CardCache.Scan) background(((CardCache.Scan) result)::close);
                });
            } catch (Exception e) {
                String message = record(app, e);
                MAIN.post(() -> { if (alive(a)) error.accept(message); });
            }
        });
    }
    public static String record(Context c, Exception e) {
        String message = CardCache.detail(e);
        c.getSharedPreferences("card-diagnostic", 0).edit().putString("failure", message)
                .putString("failureVersion", BuildConfig.VERSION_NAME).apply();
        return message;
    }
    public static void message(Activity a, String text) {
        Toast.makeText(a, text, Toast.LENGTH_LONG).show();
    }

    public static CacheAccess.Target target(Context c) {
        return CacheAccess.Target.forMode(c.getSharedPreferences("set", 0).getInt("isUseNew", Config.defaultSet));
    }
    public static CardCache cache(Context c, CacheAccess.Target target, cmdUtil shell) throws IOException {
        File previews = new File(c.getCacheDir(), "card-previews");
        if (!cleaned) {
            CardCache.removeTree(previews);
            cleaned = true;
        }
        CardList.initLocalCardList(c);
        CacheAccess access = new CacheAccess(shell, CacheLocation.forTarget(c, target), target != CacheAccess.Target.ONEPLUS);
        return new CardCache(access, CardIO::isImage,
                new File(new File(c.getFilesDir(), "card-backups"), target.name()), previews);
    }

    public static boolean isImage(byte[] bytes) {
        Bitmap sample = decode(bytes, 256);
        if (sample == null) return false;
        sample.recycle();
        return true;
    }

    private static Bitmap decode(byte[] bytes, int maxSide) {
        if (bytes.length == 0 || bytes.length > cmdUtil.IMAGE_LIMIT) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0
                || (long)options.outWidth * options.outHeight > 64000000L) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > maxSide)
            options.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    public static byte[] artwork(Context c, File source, String name, boolean watermark) throws IOException {
        byte[] bytes = CardCache.readFile(source);
        if (!watermark || !CardList.checkChinese(name)) return bytes;
        Bitmap background = decode(bytes, 2048);
        if (background == null) throw new CardCache.Problem("自定义图片无法解码");
        if (!name.contains("门禁卡")) {
            boolean bank = name.matches("(?s).*[银行信].*") || name.contains("闪付");
            Bitmap overlay = BitmapFactory.decodeResource(c.getResources(), bank ? R.drawable.union_pay : R.drawable.china_t_union);
            Bitmap merged = BitmapUtils.mergeBitmap(background, overlay);
            background.recycle();
            overlay.recycle();
            background = merged;
        }
        Bitmap result = MainUtils.AddTextToBitmap(background, name.split(" ", 2)[0]);
        background.recycle();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!result.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new CardCache.Problem("水印图片编码失败");
            return out.toByteArray();
        } finally { result.recycle(); }
    }

    public static List<String> associated(String selected, List<File> files, boolean enabled) {
        String label = CardList.getCardName(selected);
        if (!enabled || !CardList.checkChinese(label)) return Collections.singletonList(selected);
        List<String> names = new ArrayList<>();
        for (File f : files) if (CardList.getCardName(f.getName()).equals(label)) names.add(f.getName());
        return names;
    }

    public static String refresh(Context c, CacheAccess.Target target, cmdUtil shell) {
        SharedPreferences pref = c.getSharedPreferences("set", 0);
        if (!pref.getBoolean("pkill", Config.default_PKILL)) return "";
        try {
            cmdUtil.Result r = shell.run("am force-stop " + cmdUtil.quote(target.pkg), null, 4096);
            if (r.exitCode != 0) throw new cmdUtil.Failure("目标应用刷新失败", r.exitCode, shell.path());
            return "";
        } catch (IOException e) {
            return "\n" + record(c, e) + "，请手动重新打开目标应用";
        }
    }

    public static File importImage(Context c, Uri uri) throws IOException {
        if (uri == null) throw new CardCache.Problem("请选择可读取的图片文档");
        boolean legacyFile = android.os.Build.VERSION.SDK_INT < 29 && "file".equals(uri.getScheme());
        if (!legacyFile && !"content".equals(uri.getScheme())) throw new CardCache.Problem("请选择可读取的图片文档");
        String name = "自定义卡面.png";
        byte[] bytes;
        if (legacyFile) {
            String path = uri.getPath();
            if (path == null) throw new CardCache.Problem("缺少图片路径");
            File source = new File(path).getCanonicalFile();
            File shared = android.os.Environment.getExternalStorageDirectory().getCanonicalFile();
            if (!source.getPath().startsWith(shared.getPath() + File.separator) || !source.isFile())
                throw new CardCache.Problem("请选择共享存储中的图片");
            bytes = CardCache.readFile(source);
            name = source.getName();
        } else {
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new CardCache.Problem("图片文档无法打开");
                bytes = CardCache.readBounded(in);
            }
            try (Cursor cursor = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String given = cursor.getString(0);
                    if (given != null && given.length() <= 120 && given.matches("[^/\\\\\\p{Cntrl}]+")
                            && !given.equals(".") && !given.equals("..")) name = given;
                }
            } catch (RuntimeException ignored) { /* Providers can omit display names. */ }
        }
        if (!isImage(bytes)) throw new CardCache.Problem("文档不是有效图片");
        File root = new File(c.getCacheDir(), "imports");
        File[] old = root.listFiles();
        if (old != null) for (File f : old) {
            if (System.currentTimeMillis() - f.lastModified() > TimeUnit.DAYS.toMillis(1)) CardCache.removeTree(f);
        }
        File dir = new File(root, UUID.randomUUID().toString());
        CardCache.privateDir(dir);
        File image = new File(dir, name);
        CardCache.writePrivate(image, bytes, false);
        return image;
    }
}
