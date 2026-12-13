package com.hy.mipaycard;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import androidx.documentfile.provider.DocumentFile;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Custom material for the home grid. Called on the card I/O worker. */
final class HomeGallery {
    final List<Card> cards = new ArrayList<>();
    final List<String> notices = new ArrayList<>();

    static HomeGallery load(Context context, boolean canReadLocal) {
        HomeGallery gallery = new HomeGallery();
        if (canReadLocal) gallery.addLocal(Config.fileWork(context));
        String tree = context.getSharedPreferences("data", Context.MODE_PRIVATE).getString("uri", "");
        if (!tree.isEmpty() && Build.VERSION.SDK_INT >= 21) gallery.addTree(context, tree);
        return gallery;
    }

    private void addLocal(File list) {
        try {
            if (!list.isAbsolute() || (!list.isDirectory() && !list.mkdirs())) throw new IOException();
            addDirectory(list);
        } catch (IOException | SecurityException e) {
            notices.add("本地卡面目录暂不可读");
        }
    }

    private void addDirectory(File directory) throws IOException {
        File[] files = directory.listFiles();
        if (files == null) throw new IOException();
        Arrays.sort(files);
        for (File file : files) {
            if (file.getName().startsWith(".mipaycard-save-") && file.getName().endsWith(".tmp")) continue;
            if (!file.isFile() || !possibleImage(CardListProvider.getTypeForName(file.getName()))) continue;
            try (InputStream input = new FileInputStream(file)) {
                if (imageBounds(input)) cards.add(new Card(file));
            } catch (IOException | SecurityException ignored) {
                // A file can disappear while the user or a provider is changing this directory.
            }
        }
    }

    private void addTree(Context context, String savedUri) {
        try {
            DocumentFile tree = DocumentFile.fromTreeUri(context, Uri.parse(savedUri));
            if (tree == null || !tree.canRead()) {
                notices.add("外部卡面目录暂不可读，可在菜单中重新选择目录");
                return;
            }
            for (DocumentFile file : tree.listFiles()) {
                String type = file.getType();
                if (file.isDirectory() || !possibleImage(type)) continue;
                if (type != null && type.startsWith("image/")) {
                    // Content providers may be remote. Glide opens typed images as they become visible.
                    cards.add(new Card(file));
                    continue;
                }
                try (InputStream input = context.getContentResolver().openInputStream(file.getUri())) {
                    if (input != null && imageBounds(input)) cards.add(new Card(file));
                } catch (IOException | SecurityException ignored) { }
            }
        } catch (IllegalArgumentException | SecurityException e) {
            notices.add("外部卡面目录暂不可读，可在菜单中重新选择目录");
        }
    }

    private static boolean possibleImage(String type) {
        return type == null || type.isEmpty() || type.startsWith("image/") || type.equals("application/octet-stream");
    }

    private static boolean imageBounds(InputStream input) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(input, null, options);
        return options.outWidth > 0 && options.outHeight > 0;
    }
}
