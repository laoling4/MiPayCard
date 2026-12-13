package com.hy.mipaycard;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import com.hy.mipaycard.Utils.CardIO;

public class OpenActivity extends AppCompatActivity {
    private Uri uri;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = getIntent();
        if (Intent.ACTION_VIEW.equals(intent.getAction())) uri = intent.getData();
        else if (Intent.ACTION_SEND.equals(intent.getAction())) uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (uri == null) { finish(); return; }
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29 && "file".equals(uri.getScheme())
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        } else importSelected();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != 1) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) importSelected();
        else { CardIO.message(this, "共享图片读取权限未授予"); finish(); }
    }

    private void importSelected() {
        CardIO.task(this, () -> CardIO.importImage(this, uri), image -> {
            Intent next = new Intent(this, BitmapCropActivity.class);
            next.putExtra(Config.open_Crop, image.getPath());
            startActivity(next);
            finish();
        }, text -> { CardIO.message(this, text); finish(); });
    }
}
