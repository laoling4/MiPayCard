package com.hy.mipaycard;

import android.annotation.TargetApi;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;

import androidx.appcompat.app.AlertDialog;

import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.TextView;
import android.widget.Toast;

import com.hy.mipaycard.Utils.CardList;
import com.hy.mipaycard.Utils.cmdUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;


import static com.hy.mipaycard.Config.fileWork;
import android.app.Activity;
import com.hy.mipaycard.Utils.CacheAccess;
import com.hy.mipaycard.Utils.CardCache;
import com.hy.mipaycard.Utils.CardIO;

public class MainUtils {

    public static void getTsm(Context context){
        if(!isInstallApp(context,"com.miui.tsmclient") && !isInstallApp(context,"com.finshell.wallet") && !isInstallApp(context,"com.mipay.wallet")){
            Toast.makeText(context,"您的设备可能不支持本APP",Toast.LENGTH_LONG).show();
        }
    }

    public static void getCard(Activity activity) {
        CardIO.task(activity, () -> {
            File dir = fileWork(activity).getParentFile();
            CardCache.mkdir(dir);
            CardCache cache = CardIO.cache(activity, CacheAccess.Target.TRANSIT, new cmdUtil());
            try (CardCache.Scan scan = cache.scan()) {
                if (scan.images.isEmpty()) throw new CardCache.Problem("没有可提取的有效图片");
                StringBuilder info = new StringBuilder();
                int number = 0;
                for (File image : scan.images) {
                    File dest = new File(getFilePath(dir, "card" + (++number)));
                    CardCache.write(dest, CardCache.readFile(image), false);
                    info.append("CardFile: ").append(image.getName()).append("\nCardName: ")
                        .append(CardList.getCardName(image.getName())).append("\nFileName: ")
                        .append(dest.getName()).append("\n\n");
                }
                try (FileOutputStream out = new FileOutputStream(new File(dir, "CardInfo.txt"), true)) {
                    out.write(info.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                return "已提取 " + number + " 张，储存在\n" + dir.getPath();
            }
        }, message -> CardIO.message(activity, message), message -> CardIO.message(activity, message));
    }

    private static String getFilePath(File filePath, String fileName){
        File file = new File(filePath,fileName+".png");
        if(!file.exists()){
            return file.getPath();
        } else {
            int i=0;
            boolean bool = true;
            do{
                i++;
                file = new File(filePath,fileName+"_"+i+".png");
                if(!file.exists()){
                    bool=false;
                }
            }while(bool);
            return file.getPath();
        }
    }

    public static void initOther(Context context, SharedPreferences pref) {
        CardIO.background(() -> CardList.initLocalCardList(context.getApplicationContext()));
    }

    public static void copyToClipboard(Context context, String text) {
        ClipboardManager systemService = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        systemService.setPrimaryClip(ClipData.newPlainText("text", text));
    }

    public static void showAboutDialog(final Context context){
        String aboutText = CardList.getAboutText();
        if (aboutText.equals("关于信息")) {
            aboutText = context.getString(R.string.about_text);
        }
        TextView textView = new TextView(context);
        textView.setText(R.string.about_text2);
        new AlertDialog.Builder(context)
                .setTitle("关于")
                .setMessage("MiPayCard KSU Edition " + BuildConfig.VERSION_NAME + "\n原项目作者：gddhy\n\n" + aboutText)
                .setView(textView)
                .setPositiveButton("返回",null)
                .show();
    }

    public static boolean isInstallApp(Context context, String packageName) {
        try {
            context.getPackageManager().getApplicationInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException missing) { return false; }
    }


    //http://hautxsh.iteye.com/blog/1495012
    public static Bitmap toRoundCorner(Bitmap bitmap, int pixels) {

        Bitmap output = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        final int color = 0xff424242;
        final Paint paint = new Paint();
        final Rect rect = new Rect(0, 0, bitmap.getWidth(), bitmap.getHeight());
        final RectF rectF = new RectF(rect);
        final float roundPx = pixels;

        paint.setAntiAlias(true);
        canvas.drawARGB(0, 0, 0, 0);
        paint.setColor(color);
        canvas.drawRoundRect(rectF, roundPx, roundPx, paint);

        paint.setXfermode(new PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(bitmap, rect, rect, paint);

        return output;
    }

    //https://blog.csdn.net/weixin_33739627/article/details/89690304
    public static void saveBitmapAsPng(Bitmap bmp,File f) {
        try {
            FileOutputStream out = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
            out.close();
        } catch (FileNotFoundException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }


    //来自https://blog.csdn.net/meixi_android/article/details/83509210，有修改
    public static Bitmap AddTextToBitmap(Bitmap mBitmap,String text) {
        //获取原始图片与水印图片的宽与高
        int mBitmapWidth = mBitmap.getWidth();
        int mBitmapHeight = mBitmap.getHeight();
        Bitmap mNewBitmap = Bitmap.createBitmap(mBitmapWidth, mBitmapHeight, Bitmap.Config.ARGB_8888);
        Canvas mCanvas = new Canvas(mNewBitmap);
        //向位图中开始画入MBitmap原始图片
        mCanvas.drawBitmap(mBitmap,0,0,null);
        //添加文字
        Paint mPaint = new Paint();
        mPaint.setColor(getBitmapColorIsDark(mBitmap)? Color.WHITE:Color.BLACK);
        mPaint.setTextSize(48);
        Typeface font = Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD);
        mPaint.setTypeface(font);
        //水印的位置坐标
        mCanvas.drawText(text, 10,60,mPaint);
        mCanvas.save();//Canvas.ALL_SAVE_FLAG
        mCanvas.restore();

        return mNewBitmap;
    }

    //获取图片字体颜色 黑false 白true
    public static boolean getBitmapColorIsDark (Bitmap bitmap){
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] color = new int[5];
        color[0] = bitmap.getPixel(w / 2, h / 2);
        color[1] = bitmap.getPixel(w / 4, h / 4);
        color[2] = bitmap.getPixel(w / 4, h * 3 / 4);
        color[3] = bitmap.getPixel(w * 3 / 4, h / 4);
        color[4] = bitmap.getPixel(w * 3 / 4, h * 3 / 4);
        int c = 0;
        for (int i = 0; i <= 4; i++) {
            if (isDark(color[i])) c++;
            else c--;
        }
        return c >= 0;
    }

    //判断颜色深浅
    public static boolean isDark(int color) {
        Double r,g,b;
        r = (double) Color.red(color);
        g = (double) Color.green(color);
        b = (double) Color.blue(color);
        return isDark(r,g,b);
    }
    /**
     * 根据RGB值判断 深色与浅色
     * @param r
     * @param g
     * @param b
     * @return
     */
    private static boolean isDark(Double r, Double g, Double b){
        return !(r * 0.299 + g * 0.578 + b * 0.114 >= 192);
    }

    public static void toSelfSetting(Context context) {
        Intent mIntent = new Intent();
        mIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        mIntent.setAction("android.settings.APPLICATION_DETAILS_SETTINGS");
        mIntent.setData(Uri.fromParts("package", context.getPackageName(), null));
        context.startActivity(mIntent);
    }

    public static int getMiWalletVersion(Context context){
            String verName = "0";
            try {
                verName = context.getPackageManager().
                        getPackageInfo("com.mipay.wallet", 0).versionName;
            } catch (PackageManager.NameNotFoundException e) {
                e.printStackTrace();
            }
            if(verName.contains(".")){
                verName = verName.substring(0,verName.indexOf("."));
            }
            return Integer.parseInt(verName);
    }

    //https://developer.huawei.com/consumer/cn/doc/50127#h1-2-
    public static void saveBitmapToFile(Context context, Bitmap bitmap, String title, String discription) {
        MediaStore.Images.Media.insertImage(context.getContentResolver(), bitmap, title, discription);
    }

    //复制沙盒私有文件到公共目录下，来自csdn
    @TargetApi(Build.VERSION_CODES.Q)
    public static void copyPrivateToPictures(Context context, File orgFile, String displayName){
        ContentValues values = new ContentValues();
        //values.put(MediaStore.Images.Media.DESCRIPTION, "This is a file");
        values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.Files.FileColumns.MIME_TYPE, "image/*");//MediaStore对应类型名
        values.put(MediaStore.Files.FileColumns.TITLE, displayName);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES +"/MiPayCard");//公共目录下目录名

        Uri external = MediaStore.Images.Media.EXTERNAL_CONTENT_URI; //内部存储的Pictures路径
        ContentResolver resolver = context.getContentResolver();

        Uri insertUri = resolver.insert(external, values);//使用ContentResolver创建需要操作的文件
        //Log.i("Test--","insertUri: " + insertUri);

        InputStream ist=null;
        OutputStream ost = null;
        try {
            ist=new FileInputStream(orgFile);
            if (insertUri != null) {
                ost = resolver.openOutputStream(insertUri);
            }
            if (ost != null) {
                byte[] buffer = new byte[4096];
                int byteCount = 0;
                while ((byteCount = ist.read(buffer)) != -1) {  // 循环从输入流读取 buffer字节
                    ost.write(buffer, 0, byteCount);        // 将读取的输入流写入到输出流
                }
                // write what you want
            }
        } catch (IOException e) {
            //Log.i("copyPrivateToDownload--","fail: " + e.getCause());
        } finally {
            try {
                if (ist != null) {
                    ist.close();
                }
                if (ost != null) {
                    ost.close();
                }
            } catch (IOException e) {
                //Log.i("copyPrivateToDownload--","fail in close: " + e.getCause());
            }
        }
    }


    /* *
     * 保存多媒体文件到公共集合目录
     * @param uri：多媒体数据库的Uri
     * @param context
     * @param mimeType：需要保存文件的mimeType
     * @param displayName：显示的文件名字
     * @param description：文件描述信息
     * @param saveFileName：需要保存的文件名字
     * @param saveSecondaryDir：保存的二级目录
     * @param savePrimaryDir：保存的一级目录
     * @return 返回插入数据对应的uri
     * /
    /*
    public static String insertMediaFile(Uri uri, Context context, String mimeType,
                                         String displayName, String description, String saveFileName, String saveSecondaryDir, String savePrimaryDir) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, displayName);
        values.put(MediaStore.Images.Media.DESCRIPTION, description);
        values.put(MediaStore.Images.Media.MIME_TYPE, mimeType);
        values.put(MediaStore.Images.Media.PRIMARY_DIRECTORY, savePrimaryDir);
        values.put(MediaStore.Images.Media.SECONDARY_DIRECTORY, saveSecondaryDir);
        Uri url = null;
        String stringUrl = null;    / * value to be returned * /
        ContentResolver cr = context.getContentResolver();
        try {
            url = cr.insert(uri, values);
            if (url == null) {
                return null;
            }
            byte[] buffer = new byte[4096];
            ParcelFileDescriptor parcelFileDescriptor = cr.openFileDescriptor(url, "w");
            FileOutputStream fileOutputStream =
                    new FileOutputStream(parcelFileDescriptor.getFileDescriptor());
            InputStream inputStream = context.getResources().getAssets().open(saveFileName);
            while (true) {
                int numRead = inputStream.read(buffer);
                if (numRead == -1) {
                    break;
                }
                fileOutputStream.write(buffer, 0, numRead);
            }
            fileOutputStream.flush();
        } catch (Exception e) {
            Log.e(TAG, "Failed to insert media file", e);
            if (url != null) {
                cr.delete(url, null, null);
                url = null;
            }
        }
        if (url != null) {
            stringUrl = url.toString();
        }
        return stringUrl;
    }*/


    //miui12无法获取主题状态，原生（魔趣）可以正常使用
    public static boolean isDarkTheme(Context context) {
        final int flag = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK ;
        return flag == Configuration.UI_MODE_NIGHT_YES ;
    }
}
