package com.hy.mipaycard;

import android.content.Context;
import android.net.Uri;
import androidx.annotation.DrawableRes;
import androidx.documentfile.provider.DocumentFile;
import com.hy.mipaycard.Utils.CardCache;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

public class Card {
    private final String name;
    private final Uri uri;
    private final File imageFile;
    @DrawableRes private final int artwork;
    final String revision;

    private Card(String name, File imageFile, Uri uri, @DrawableRes int artwork, String revision) {
        this.name = name;
        this.imageFile = imageFile;
        this.uri = uri;
        this.artwork = artwork;
        this.revision = revision;
    }

    public Card(String name, File imageFile) {
        this(name, imageFile, null, 0, imageFile.lastModified() + ":" + imageFile.length());
    }
    public Card(String name, Uri uri) { this(name, null, uri, 0, null); }
    public Card(DocumentFile document) {
        this(displayName(document.getName()), null, document.getUri(), 0, document.lastModified() + ":" + document.length());
    }
    public Card(File file) { this(displayName(file.getName()), file); }

    private static String displayName(String filename) {
        if (filename == null || filename.isEmpty()) return "自定义卡面";
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    static List<Card> bundled() {
        return Arrays.asList(new Card("招行初音卡", null, null, R.drawable.home_miku, null),
                new Card("天依柠檬卡", null, null, R.drawable.home_luotianyi, null));
    }

    boolean isBundled() { return artwork != 0; }
    public boolean isFile() { return imageFile != null; }
    public String getName() { return name; }
    public File getImageFile() { return imageFile; }
    public Uri getUri() { return uri; }

    Object preview() {
        if (isBundled()) return artwork;
        return isFile() ? imageFile : uri;
    }

    // The grid decodes packaged resources directly. Produce an ordinary image file
    // on the I/O worker only when the user opens a tool that accepts a file path.
    File bundledSource(Context context) throws IOException {
        File dir = new File(context.getFilesDir(), "bundled-artwork");
        CardCache.privateDir(dir);
        File image = new File(dir, name + ".webp");
        byte[] bytes;
        try (InputStream input = context.getResources().openRawResource(artwork)) {
            bytes = CardCache.readBounded(input);
        }
        if (image.isFile() && image.length() == bytes.length && Arrays.equals(CardCache.readFile(image), bytes))
            return image;
        File part = new File(dir, name + ".part");
        try {
            CardCache.writePrivate(part, bytes, false);
            if (!part.renameTo(image)) throw new CardCache.Problem("内置卡面写入失败");
        } finally {
            if (part.exists()) part.delete();
        }
        return image;
    }
}
