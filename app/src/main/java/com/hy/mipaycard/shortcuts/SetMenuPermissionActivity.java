package com.hy.mipaycard.shortcuts;

import android.content.SharedPreferences;
import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

public class SetMenuPermissionActivity extends AppCompatActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences prefs = getSharedPreferences("set", MODE_PRIVATE);
        boolean enabled = prefs.getBoolean("setAuto", false);
        new AlertDialog.Builder(this).setTitle("卡面图片只读保护")
                .setMessage("当前" + (enabled ? "已开启" : "已关闭") + "。开启后，下次替换会移除所选图片的写权限。"
                        + "恢复备份会还原该图片的原权限。钱包仍可自行重建缓存。")
                .setPositiveButton(enabled ? "关闭保护" : "开启保护", (d, w) ->
                        prefs.edit().putBoolean("setAuto", !enabled).apply())
                .setNegativeButton("返回", null).setOnDismissListener(d -> finish()).show();
    }
}
