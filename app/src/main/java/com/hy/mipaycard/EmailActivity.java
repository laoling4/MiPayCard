package com.hy.mipaycard;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;

import com.hy.mipaycard.Utils.CardList;
import com.hy.mipaycard.Utils.cmdUtil;
import com.hy.mipaycard.Utils.CardIO;
import com.hy.mipaycard.Utils.CardCache;
import com.hy.mipaycard.Utils.CacheAccess.Target;

import java.io.File;
import java.util.ArrayList;


public class EmailActivity extends AppCompatActivity {
    private final ArrayList<Uri> attachments = new ArrayList<>();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        CardIO.task(this, () -> {
            CardCache cache = CardIO.cache(this, Target.TRANSIT, new cmdUtil());
            File dir = new File(getCacheDir(), "card-share");
            CardCache.removeTree(dir);
            CardCache.privateDir(dir);
            StringBuilder text = new StringBuilder();
            try (CardCache.Scan scan = cache.scan()) {
                if (scan.images.isEmpty()) throw new CardCache.Problem("没有可提交的有效卡面");
                for (File image : scan.images) {
                    if (CardList.checkChinese(CardList.getCardName(image.getName()))) continue;
                    File copy = new File(dir, "Card" + (attachments.size() + 1) + ".png");
                    CardCache.writePrivate(copy, CardCache.readFile(image), false);
                    attachments.add(FileProvider.getUriForFile(this, getPackageName() + ".FileProvider", copy));
                    text.append("CardFile: ").append(image.getName()).append("\nCardName: \nFileName: ")
                            .append(copy.getName()).append("\n\n");
                }
            }
            return text.toString();
        }, this::showDraft, text -> { CardIO.message(this, text); finish(); });
    }

    private void showDraft(String text) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("卡面适配")
                .setMessage(attachments.isEmpty() ? "本机已读取的卡面都已适配"
                        : "将交给邮箱应用 " + attachments.size() + " 张图片和对应的缓存名称。请填写卡面名称后自行发送。")
                .setPositiveButton("返回", null)
                .setNeutralButton("加群交流", (d, w) -> joinQQGroup(this, "N-A6occcPxGl_v-PEHCr3Hi0XwyQXyii"))
                .setOnDismissListener(d -> finish());
        if (!attachments.isEmpty()) dialog.setNegativeButton("提交适配", (d, w) -> {
            Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                    .putExtra(Intent.EXTRA_EMAIL, new String[]{"gddhy@foxmail.com", "2715655450@qq.com"})
                    .putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, "卡面适配")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, attachments)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "请选择邮箱应用"));
        });
        dialog.show();
    }

    /****************
     *
     * 发起添加群流程。群号：MI Pay卡片美化交流群(580239210) 的 key 为： N-A6occcPxGl_v-PEHCr3Hi0XwyQXyii
     * 调用 joinQQGroup(N-A6occcPxGl_v-PEHCr3Hi0XwyQXyii) 即可发起手Q客户端申请加群 MI Pay卡片美化交流群(580239210)
     *
     * @param key 由官网生成的key
     * @return 返回true表示呼起手Q成功，返回fals表示呼起失败
     ******************/
    public static boolean joinQQGroup(Context context, String key) {
        Intent intent = new Intent();
        intent.setData(Uri.parse("mqqopensdkapi://bizAgent/qm/qr?url=http%3A%2F%2Fqm.qq.com%2Fcgi-bin%2Fqm%2Fqr%3Ffrom%3Dapp%26p%3Dandroid%26k%3D" + key));
        // 此Flag可根据具体产品需要自定义，如设置，则在加群界面按返回，返回手Q主界面，不设置，按返回会返回到呼起产品界面    //intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            // 未安装手Q或安装的版本不支持
            return false;
        }
    }
}
