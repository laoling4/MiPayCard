package com.hy.mipaycard.shortcuts;

import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.hy.mipaycard.Utils.CacheAccess.Target;
import com.hy.mipaycard.Utils.CardCache;
import com.hy.mipaycard.Utils.CardIO;
import com.hy.mipaycard.Utils.CardList;
import com.hy.mipaycard.Utils.cmdUtil;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CardDefaultActivity extends AppCompatActivity {
    private CardCache cache;
    private final cmdUtil shell = new cmdUtil();
    private Target target;
    private final List<String> names = new ArrayList<>(), backed = new ArrayList<>();
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        target = CardIO.target(this);
        CardIO.task(this, () -> {
            cache = CardIO.cache(this, target, shell);
            try (CardCache.Scan scan = cache.scan()) {
                for (File f : scan.images) {
                    names.add(f.getName());
                    if (cache.hasOriginal(f.getName())) backed.add(f.getName());
                }
                if (names.isEmpty()) throw new CardCache.Problem("没有可恢复的有效卡面");
            }
            return CardList.getCardName(names.toArray(new String[0]));
        }, labels -> {
            AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("恢复" + target.title + "卡面")
                    .setItems(labels, (d, i) -> select(names.get(i)))
                    .setNegativeButton("返回", (d, w) -> finish()).setOnCancelListener(d -> finish());
            if (!backed.isEmpty()) dialog.setPositiveButton("恢复全部备份", (d, w) -> restore(backed, false));
            dialog.show();
        }, this::end);
    }
    private void select(String name) {
        if (backed.contains(name)) { restore(Collections.singletonList(name), false); return; }
        new AlertDialog.Builder(this).setTitle("这张卡面没有备份")
                .setMessage("移除这张图片缓存后，请打开目标应用重新获取默认卡面。")
                .setPositiveButton("移除这张图片", (d, w) -> restore(Collections.singletonList(name), true))
                .setNegativeButton("返回", (d, w) -> finish()).setOnCancelListener(d -> finish()).show();
    }
    private void restore(List<String> selected, boolean evict) {
        CardIO.task(this, () -> {
            if (evict) cache.evictLegacy(selected.get(0)); else cache.restore(selected);
            return (evict ? "已移除图片缓存" : "已从备份恢复 " + selected.size() + " 张卡面")
                    + CardIO.refresh(this, target, shell);
        }, this::end, this::end);
    }
    private void end(String message) { CardIO.message(this, message); finish(); }
}
