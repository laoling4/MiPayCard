package com.hy.mipaycard.SetCard;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import com.hy.mipaycard.Config;
import com.hy.mipaycard.SetCard.OnePlus.SetCardOnePlusActivity;
import com.hy.mipaycard.SetCard.set_card.SetCardNewActivity;
import com.hy.mipaycard.SetCard.set_card_img_title.SetCardImgActivity;

public class SetCardActivity extends AppCompatActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int mode = getSharedPreferences("set", MODE_PRIVATE).getInt("isUseNew", Config.defaultSet);
        Class<?> screen = SetCardNewActivity.class;
        if (mode == 3) screen = SetCardOnePlusActivity.class;
        if (mode == 2) screen = SetCardImgActivity.class;
        Intent intent = new Intent(this, screen);
        intent.putExtra(Config.file_Path, getIntent().getStringExtra(Config.file_Path));
        intent.putExtra(Config.is_Auto, getIntent().getBooleanExtra(Config.is_Auto, false));
        startActivity(intent);
        finish();
    }
}
