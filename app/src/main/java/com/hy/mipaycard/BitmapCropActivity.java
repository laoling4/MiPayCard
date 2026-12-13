package com.hy.mipaycard;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import com.bumptech.glide.Glide;
import com.hy.mipaycard.SetCard.SetCardActivity;
import com.hy.mipaycard.Utils.CardCache;
import com.hy.mipaycard.Utils.CardIO;
import com.yalantis.ucrop.UCrop;
import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;

public class BitmapCropActivity extends AppCompatActivity {
    private File source, cropped;
    private SharedPreferences pref;
    private String saveName;
    private boolean save, auto, cropping;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String path = getIntent().getStringExtra(Config.open_Crop);
        if (path == null) { finish(); return; }
        source = new File(path);
        pref = getSharedPreferences("set", MODE_PRIVATE);
        saveName = source.getName();
        if (state != null && state.getBoolean("cropping")) {
            cropped = new File(state.getString("output"));
            saveName = state.getString("name");
            save = state.getBoolean("save");
            auto = state.getBoolean("auto");
            cropping = true;
            return;
        }
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_add, null);
        Glide.with(this).load(source).into((ImageView)view.findViewById(R.id.dialog_bmp));
        EditText name = view.findViewById(R.id.dialog_edit);
        name.setText(saveName);
        CheckBox store = view.findViewById(R.id.dialog_checkbox);
        CheckBox logo = view.findViewById(R.id.dialog_checkbox_logo);
        store.setChecked(pref.getBoolean("CropAutoSave", false));
        logo.setChecked(pref.getBoolean("isAuto", false));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("已选择图片").setView(view)
                .setPositiveButton("直接应用", null).setNegativeButton("裁剪", null)
                .setNeutralButton("返回", null).setOnCancelListener(d -> finish()).create();
        dialog.show();
        android.widget.Button back = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        back.setText(store.isChecked() ? "仅保存" : "返回");
        store.setOnCheckedChangeListener((button, checked) -> back.setText(checked ? "仅保存" : "返回"));
        back.setOnClickListener(v -> {
            if (store.isChecked() && !name(name)) return;
            remember(store, logo);
            dialog.dismiss();
            if (save) complete(source, false);
            else finish();
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!name(name)) return;
            remember(store, logo);
            dialog.dismiss();
            complete(source, true);
        });
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            if (!name(name)) return;
            remember(store, logo);
            dialog.dismiss();
            CardIO.task(this, () -> {
                File dir = new File(getCacheDir(), "crop");
                CardCache.mkdir(dir);
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) {
                    if (System.currentTimeMillis() - f.lastModified() > 86400000L) f.delete();
                }
                return new File(dir, UUID.randomUUID() + ".png");
            }, file -> {
                cropped = file;
                cropping = true;
                UCrop.of(Uri.fromFile(source), Uri.fromFile(cropped)).withAspectRatio(192, 121)
                        .withMaxResultSize(960, 605).start(this);
            }, this::error);
        });
    }

    private boolean name(EditText edit) {
        String text = edit.getText().toString().trim();
        if (text.isEmpty() || text.equals(".") || text.equals("..") || text.contains("/") || text.indexOf(0) >= 0) {
            edit.setError("请输入有效的图片名称");
            return false;
        }
        saveName = text;
        return true;
    }
    private void remember(CheckBox store, CheckBox logo) {
        save = store.isChecked();
        auto = logo.isChecked();
        pref.edit().putBoolean("CropAutoSave", save).putBoolean("isAuto", auto).apply();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (cropping && cropped != null) {
            out.putBoolean("cropping", true);
            out.putString("output", cropped.getPath());
            out.putString("name", saveName);
            out.putBoolean("save", save);
            out.putBoolean("auto", auto);
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != UCrop.REQUEST_CROP) return;
        cropping = false;
        if (result != RESULT_OK || cropped == null) { finish(); return; }
        CardIO.task(this, () -> {
            Bitmap bmp = BitmapFactory.decodeFile(cropped.getPath());
            if (bmp == null) throw new CardCache.Problem("裁剪结果无法解码");
            Bitmap rounded = MainUtils.toRoundCorner(bmp, 40);
            bmp.recycle();
            try (FileOutputStream out = new FileOutputStream(cropped)) {
                if (!rounded.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new CardCache.Problem("裁剪图片保存失败");
            } finally { rounded.recycle(); }
            return cropped;
        }, file -> complete(file, true), this::error);
    }

    private void complete(File file, boolean apply) {
        CardIO.task(this, () -> {
            if (save) {
                File dir = Config.fileWork(this);
                CardCache.mkdir(dir);
                File dest = new File(dir, saveName);
                File staged = File.createTempFile(".mipaycard-save-", ".tmp", dir);
                try {
                    CardCache.write(staged, CardCache.readFile(file), true);
                    if (!staged.renameTo(dest)) throw new CardCache.Problem("图片未能保存到列表");
                } finally {
                    if (staged.exists()) staged.delete();
                }
                MainActivity.ref_media(this, dest);
            }
            return file.getPath();
        }, path -> {
            if (save) {
                LocalBroadcastManager.getInstance(this).sendBroadcast(new Intent(Config.localAction));
                if (!apply) CardIO.message(this, "已保存到首页");
            }
            if (apply) startActivity(new Intent(this, SetCardActivity.class).putExtra(Config.file_Path, path)
                    .putExtra(Config.is_Auto, auto));
            finish();
        }, this::error);
    }
    private void error(String text) { CardIO.message(this, text); finish(); }
}
