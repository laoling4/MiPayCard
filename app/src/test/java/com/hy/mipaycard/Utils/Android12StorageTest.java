package com.hy.mipaycard.Utils;

import android.app.Application;
import android.content.Context;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowContentResolver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, manifest = Config.NONE, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Android12StorageTest {
    @Test public void contentUriWithoutFilesystemPathUsesPrivateCacheAndRealImageDecode() throws Exception {
        assertEquals(31, Build.VERSION.SDK_INT);
        Context app = RuntimeEnvironment.getApplication();
        Bitmap bitmap = Bitmap.createBitmap(480, 302, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        byte[] png = out.toByteArray();
        File providerFile = new File(app.getFilesDir(), "provider-data");
        CardCache.write(providerFile, png, true);
        Uri uri = Uri.parse("content://card.fixture/document/virtual-id");
        ContentProvider provider = new ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public String getType(Uri u) { return "image/png"; }
            @Override public Cursor query(Uri u, String[] p, String s, String[] a, String sort) {
                MatrixCursor result = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});
                result.addRow(new Object[]{"../../outside.png"});
                return result;
            }
            @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
                return ParcelFileDescriptor.open(providerFile, ParcelFileDescriptor.MODE_READ_ONLY);
            }
            @Override public Uri insert(Uri u, ContentValues v) { return null; }
            @Override public int delete(Uri u, String s, String[] a) { return 0; }
            @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
        };
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = "card.fixture";
        info.exported = false;
        info.grantUriPermissions = true;
        provider.attachInfo(app, info);
        ShadowContentResolver.registerProviderInternal("card.fixture", provider);
        File imported = CardIO.importImage(app, uri);
        assertTrue(imported.getCanonicalPath().startsWith(new File(app.getCacheDir(), "imports").getCanonicalPath() + "/"));
        assertEquals("自定义卡面.png", imported.getName());
        assertArrayEquals(png, CardCache.readFile(imported));
        assertTrue(CardIO.isImage(png));
        assertFalse(CardIO.isImage(new byte[]{1, 2, 3}));
        assertArrayEquals(png, CardIO.artwork(app, imported, "交通卡", false));
        byte[] watermarked = CardIO.artwork(app, imported, "门禁卡", true);
        assertTrue(CardIO.isImage(watermarked));
        assertFalse(Arrays.equals(png, watermarked));
        CardCache.write(providerFile, new byte[]{1, 2, 3}, false);
        assertThrows(java.io.IOException.class, () -> CardIO.importImage(app, uri));
    }

    @Test public void reportCopiesSanitizedLastFailure() {
        Context app = RuntimeEnvironment.getApplication();
        String detail = CardIO.record(app, new java.io.IOException("private-document-1234567890"));
        assertFalse(detail.contains("1234567890"));
        assertFalse(detail.contains("private-document"));
        String denied = CardIO.record(app, new cmdUtil.Failure("Root 未授权", 1, "/system/bin/su"));
        assertEquals(denied, app.getSharedPreferences("card-diagnostic", 0).getString("failure", ""));
        assertTrue(denied.contains("退出码 1"));
        com.hy.mipaycard.MainUtils.copyToClipboard(app, denied);
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                app.getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals(denied, clipboard.getPrimaryClip().getItemAt(0).getText().toString());
    }

    @Test public void associatedMatchUsesExactOriginalChineseDisplayName() {
        CardList.getListFromJson("[{\"CardName\":\"公交卡\",\"CardFile\":\"a.0\"},"
                + "{\"CardName\":\"公交卡\",\"CardFile\":\"b.0\"},"
                + "{\"CardName\":\"公交卡 旧\",\"CardFile\":\"c.0\"}]");
        java.util.List<File> files = Arrays.asList(new File("c.0"), new File("a.0"), new File("b.0"));
        assertEquals(Arrays.asList("a.0", "b.0"), CardIO.associated("a.0", files, true));
        assertEquals(Arrays.asList("a.0"), CardIO.associated("a.0", files, false));
    }
}
