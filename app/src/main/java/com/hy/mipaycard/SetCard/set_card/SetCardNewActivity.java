package com.hy.mipaycard.SetCard.set_card;

import android.app.ProgressDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.ListView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import com.bumptech.glide.Glide;
import com.google.android.material.appbar.CollapsingToolbarLayout;
import com.hy.mipaycard.Config;
import com.hy.mipaycard.R;
import com.hy.mipaycard.Utils.CacheAccess.Target;
import com.hy.mipaycard.Utils.CardCache;
import com.hy.mipaycard.Utils.CardDiagnostics;
import com.hy.mipaycard.Utils.CardIO;
import com.hy.mipaycard.Utils.CardList;
import com.hy.mipaycard.Utils.cmdUtil;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class SetCardNewActivity extends AppCompatActivity {
    private SharedPreferences pref;
    private Target target;
    private final cmdUtil shell = new cmdUtil();
    private CardCache cache;
    private CardCache.Scan scan;
    private File source;
    private ListView list;
    private ProgressDialog progress;
    private boolean busy, legacy, auto;

    protected boolean header() { return false; }
    protected Target target() { return CardIO.target(this); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        pref = getSharedPreferences("set", MODE_PRIVATE);
        String path = getIntent().getStringExtra(Config.file_Path);
        if (path == null) { CardIO.message(this, "缺少自定义图片"); finish(); return; }
        source = new File(path);
        auto = getIntent().getBooleanExtra(Config.is_Auto, false);
        target = target();
        legacy = target == Target.TRANSIT && pref.getInt("isUseNew", Config.defaultSet) == 0;
        setContentView(header() ? R.layout.activity_new_set : R.layout.activity_set_card_new);
        if (header()) {
            Toolbar toolbar = findViewById(R.id.toolbar);
            setSupportActionBar(toolbar);
            if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            CollapsingToolbarLayout title = findViewById(R.id.collapsing_toolbar);
            String name = source.getName();
            if (source.equals(new File(getFilesDir(), "miku.png"))) name = "招行初音卡";
            else if (source.equals(new File(getFilesDir(), "luotianyi.png"))) name = "天依柠檬卡";
            else if (name.lastIndexOf('.') > 0) name = name.substring(0, name.lastIndexOf('.'));
            title.setTitle(name);
            Glide.with(this).load(source).into((ImageView)findViewById(R.id.card_image_view));
        }
        list = findViewById(header() ? R.id.card_list_view : R.id.list_view);
        registerForContextMenu(list);
        list.setOnItemClickListener((p, v, i, id) -> replace(i));
        load();
    }

    private void load() {
        working("正在读取卡面");
        CardIO.task(this, () -> {
            if (!source.isFile() || !source.canRead()) throw new CardCache.Problem("自定义图片不存在或不可读取");
            cache = CardIO.cache(this, target, shell);
            return cache.scan();
        }, result -> {
            idle();
            if (scan != null) CardIO.background(scan::close);
            scan = result;
            if (scan.lastFailure != null) CardIO.record(this, scan.lastFailure);
            if (scan.images.isEmpty()) {
                failure("目录内没有可预览的卡面。\n" + scan.summary()
                        + (scan.lastFailure == null ? "" : "\n" + CardCache.detail(scan.lastFailure)));
                return;
            }
            if (scan.failed > 0) CardIO.message(this, scan.summary());
            List<List_card> rows = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (File file : scan.images) {
                String label = target == Target.WALLET ? file.getName() : CardList.getCardName(file.getName());
                rows.add(new List_card(label, file));
                labels.add(label);
            }
            list.setAdapter(new List_Adapter(this, R.layout.list_item, rows));
            if (legacy) new AlertDialog.Builder(this).setTitle("请选择要替换的卡面")
                    .setItems(labels.toArray(new String[0]), (d, i) -> replace(i))
                    .setNegativeButton("返回", (d, w) -> finish()).setOnCancelListener(d -> finish()).show();
        }, this::failure);
    }

    private void replace(int position) {
        if (busy || scan == null) return;
        String selected = scan.images.get(position).getName();
        List<String> names = CardIO.associated(selected, scan.images, pref.getBoolean("AssociativeReplacement", false));
        working("正在备份并替换卡面");
        CardIO.task(this, () -> {
            byte[] bytes = CardIO.artwork(this, source, CardList.getCardName(selected), auto && target != Target.WALLET);
            cache.replace(names, bytes, pref.getBoolean("setAuto", false));
            return CardIO.refresh(this, target, shell);
        }, warning -> {
            idle();
            CardIO.message(this, "已替换 " + names.size() + " 张卡面" + warning);
            finish();
        }, this::failure);
    }

    private void restore(String name, boolean evict) {
        working("正在恢复卡面");
        CardIO.task(this, () -> {
            if (!evict && !cache.hasOriginal(name)) return null;
            if (evict) cache.evictLegacy(name);
            else cache.restore(Collections.singletonList(name));
            return CardIO.refresh(this, target, shell);
        }, warning -> {
            idle();
            if (warning == null) {
                new AlertDialog.Builder(this).setTitle("此卡面没有备份")
                        .setMessage("可以移除这一张图片缓存，让目标应用下次打开时重新获取默认卡面。")
                        .setPositiveButton("移除这张图片", (d, w) -> restore(name, true))
                        .setNegativeButton("取消", null).show();
            } else {
                CardIO.message(this, (evict ? "已移除图片缓存，请打开目标应用重新加载" : "已从备份恢复卡面") + warning);
                load();
            }
        }, this::failure);
    }

    @Override public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo info) {
        super.onCreateContextMenu(menu, v, info);
        menu.add(Menu.NONE, 0, 0, "恢复默认卡面");
    }
    @Override public boolean onContextItemSelected(MenuItem item) {
        if (item.getItemId() != 0) return super.onContextItemSelected(item);
        if (!busy && scan != null) {
            int i = ((AdapterView.AdapterContextMenuInfo)item.getMenuInfo()).position;
            restore(scan.images.get(i).getName(), false);
        }
        return true;
    }

    private void working(String message) {
        busy = true;
        progress = ProgressDialog.show(this, null, message, true, false);
    }
    private void idle() {
        busy = false;
        if (progress != null) { progress.dismiss(); progress = null; }
    }
    private void failure(String text) {
        idle();
        new AlertDialog.Builder(this).setTitle("卡面操作未完成").setMessage(text)
                .setPositiveButton("重新读取", (d, w) -> load())
                .setNeutralButton("诊断", (d, w) -> CardDiagnostics.show(this))
                .setNegativeButton("返回", (d, w) -> finish()).show();
    }
    @Override public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_set, menu);
        return true;
    }
    @Override public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.id.menu_set_pkill).setChecked(pref.getBoolean("pkill", Config.default_PKILL));
        return super.onPrepareOptionsMenu(menu);
    }
    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        if (item.getItemId() != R.id.menu_set_pkill) return super.onOptionsItemSelected(item);
        pref.edit().putBoolean("pkill", !item.isChecked()).apply();
        invalidateOptionsMenu();
        return true;
    }
    @Override protected void onDestroy() {
        idle();
        if (scan != null) CardIO.background(scan::close);
        super.onDestroy();
    }
}
