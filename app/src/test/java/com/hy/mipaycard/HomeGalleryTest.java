package com.hy.mipaycard;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import com.hy.mipaycard.Utils.CardCache;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowContentResolver;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, manifest = Config.NONE, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeGalleryTest {
    private final Context app = RuntimeEnvironment.getApplication();

    private byte[] png() {
        Bitmap bitmap = Bitmap.createBitmap(48, 30, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff008a91);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        bitmap.recycle();
        return out.toByteArray();
    }

    private File listDir() throws Exception {
        File dir = com.hy.mipaycard.Config.fileWork(app);
        CardCache.mkdir(dir);
        return dir;
    }

    private static List<String> names(List<Card> cards) {
        List<String> names = new ArrayList<>();
        for (Card card : cards) names.add(card.getName());
        return names;
    }

    @Test public void emptyLibraryStillHasTwoOriginalBundledRows() {
        assertTrue(HomeGallery.load(app, false).cards.isEmpty());
        List<Card> builtIns = Card.bundled();
        assertEquals(Arrays.asList("招行初音卡", "天依柠檬卡"), names(builtIns));
        for (Card card : builtIns) {
            assertTrue(card.isBundled());
            assertTrue(card.preview() instanceof Integer);
        }
    }

    @Test public void localGalleryReadsExtensionlessAndUppercaseImagesAndIgnoresBadFiles() throws Exception {
        File dir = listDir();
        byte[] png = png();
        Files.write(new File(dir, "无后缀素材").toPath(), png);
        Files.write(new File(dir, "MY-CARD.PNG").toPath(), png);
        Files.write(new File(dir, "broken.png").toPath(), new byte[]{10, 0, 1});
        Files.write(new File(dir, "notes.txt").toPath(), new byte[]{1});
        Files.write(new File(dir, ".mipaycard-save-interrupted.tmp").toPath(), png);
        File other = new File(dir.getParentFile(), "outside-home.png");
        Files.write(other.toPath(), png);
        HomeGallery result = HomeGallery.load(app, true);
        assertTrue(result.notices.isEmpty());
        assertEquals(Arrays.asList("MY-CARD", "无后缀素材"), names(result.cards));
        for (Card card : result.cards) {
            assertFalse(card.isBundled());
            assertTrue(card.preview() instanceof File);
            assertArrayEquals(png, CardCache.readFile(card.getImageFile()));
        }
    }

    @Test public void invalidOldFolderGrantDoesNotClearTheMaterialList() throws Exception {
        Files.write(new File(listDir(), "自己的图.png").toPath(), png());
        app.getSharedPreferences("data", Context.MODE_PRIVATE).edit()
                .putString("uri", "content://home.unavailable/document/stale").commit();
        HomeGallery result = HomeGallery.load(app, true);
        assertEquals(Collections.singletonList("自己的图"), names(result.cards));
        assertEquals(1, result.notices.size());
    }

    @Test public void treeIncludesTypedImagesAndRecognizesGenericImagesByContent() throws Exception {
        String authority = "home.materials.test";
        File real = new File(app.getFilesDir(), "fixture-image");
        File broken = new File(app.getFilesDir(), "fixture-bad");
        Files.write(real.toPath(), png());
        Files.write(broken.toPath(), new byte[]{3});
        List<String> opened = new ArrayList<>();
        ContentProvider provider = new ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public String getType(Uri uri) {
                String id = DocumentsContract.getDocumentId(uri);
                if ("root".equals(id)) return Document.MIME_TYPE_DIR;
                if ("typed".equals(id)) return "image/png";
                return "application/octet-stream";
            }
            @Override public Cursor query(Uri uri, String[] columns, String s, String[] args, String order) {
                MatrixCursor cursor = new MatrixCursor(columns);
                if ("children".equals(uri.getLastPathSegment())) {
                    for (String child : Arrays.asList("typed", "untyped", "bad"))
                        cursor.newRow().add(Document.COLUMN_DOCUMENT_ID, child);
                } else {
                    String id = DocumentsContract.getDocumentId(uri);
                    MatrixCursor.RowBuilder row = cursor.newRow();
                    for (String col : columns) {
                        if (Document.COLUMN_DOCUMENT_ID.equals(col)) row.add(id);
                        else if (Document.COLUMN_MIME_TYPE.equals(col)) row.add(getType(uri));
                        else if (Document.COLUMN_DISPLAY_NAME.equals(col)) row.add(id + ("typed".equals(id) ? ".png" : ""));
                        else row.add(null);
                    }
                }
                return cursor;
            }
            @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
                String id = DocumentsContract.getDocumentId(uri);
                opened.add(id);
                return ParcelFileDescriptor.open("bad".equals(id) ? broken : real, ParcelFileDescriptor.MODE_READ_ONLY);
            }
            @Override public Uri insert(Uri uri, ContentValues values) { return null; }
            @Override public int delete(Uri uri, String s, String[] args) { return 0; }
            @Override public int update(Uri uri, ContentValues values, String s, String[] args) { return 0; }
        };
        ProviderInfo info = new ProviderInfo();
        info.authority = authority;
        info.exported = false;
        info.grantUriPermissions = true;
        provider.attachInfo(app, info);
        ShadowContentResolver.registerProviderInternal(authority, provider);
        Uri tree = DocumentsContract.buildTreeDocumentUri(authority, "root");
        app.getSharedPreferences("data", Context.MODE_PRIVATE).edit().putString("uri", tree.toString()).commit();
        Context granted = new ContextWrapper(app) {
            @Override public int checkCallingOrSelfUriPermission(Uri uri, int mode) {
                return authority.equals(uri.getAuthority()) ? PackageManager.PERMISSION_GRANTED
                        : super.checkCallingOrSelfUriPermission(uri, mode);
            }
        };
        HomeGallery result = HomeGallery.load(granted, false);
        assertTrue(result.notices.toString(), result.notices.isEmpty());
        assertEquals(Arrays.asList("typed", "untyped"), names(result.cards));
        assertEquals(Arrays.asList("untyped", "bad"), opened);
        for (Card card : result.cards) {
            assertFalse(card.isFile());
            assertEquals(authority, card.getUri().getAuthority());
        }
    }
}
