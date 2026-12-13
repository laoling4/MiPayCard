package com.hy.mipaycard;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.appcompat.widget.Toolbar;

import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.CheckBox;
import android.widget.Toast;

import com.github.clans.fab.FloatingActionButton;
import com.github.clans.fab.FloatingActionMenu;
import com.hy.mipaycard.SetCard.set_card_img_title.SetCardImgActivity;
import com.hy.mipaycard.online_card.EmailOnlineActivity;
import com.hy.mipaycard.online_card.OnlineCardActivity;
import com.hy.mipaycard.setting.SettingsActivity;
import com.hy.mipaycard.shortcuts.LauncherShortcut;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

import static com.hy.mipaycard.Config.defaultSet;
import static com.hy.mipaycard.Config.fileWork;
import static com.hy.mipaycard.EmailActivity.joinQQGroup;
import static com.hy.mipaycard.MainUtils.getCard;
import static com.hy.mipaycard.MainUtils.getTsm;
import static com.hy.mipaycard.MainUtils.initOther;
import static com.hy.mipaycard.MainUtils.showAboutDialog;
import static com.hy.mipaycard.WebBrowserActivity.openBrowser;
import static com.hy.mipaycard.shortcuts.OpenMiPayActivity.openMiPay;

public class MainActivity extends AppCompatActivity {
    private List<Card> cardList = new ArrayList<>();
    private CardAdapter adapter;
    private FloatingActionMenu fab_menu;
    private SharedPreferences pref;
    private SharedPreferences.Editor editor;
    private SwipeRefreshLayout swipeRefresh;

    private LocalBroadcast localBroadcast;

    final private int REQUEST_CODE_OPEN_DIRECTORY = 100;
    final private int NEW_SAF_CHOOSE_IMG = 101;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        pref = getSharedPreferences("set", Context.MODE_PRIVATE);
        Toolbar toolbar = findViewById(R.id.main_toolbar);
        setSupportActionBar(toolbar);
        initOther(MainActivity.this,pref);
        fab_menu = (FloatingActionMenu) findViewById(R.id.fab_menu);
        fab_menu.setClosedOnTouchOutside(true);        //点空白处关闭菜单
        initCardList();
        RecyclerView recyclerView = (RecyclerView) findViewById(R.id.recycler_view);
        GridLayoutManager layoutManager = new GridLayoutManager(this, 2);
        recyclerView.setLayoutManager(layoutManager);
        adapter = new CardAdapter(this, cardList);
        recyclerView.setAdapter(adapter);

        FloatingActionButton fab_button1 = (FloatingActionButton)findViewById(R.id.fab_exp1);
        fab_button1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                fab_menu.close(true);
                openMiPay(MainActivity.this);
            }
        });
        fab_button1.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                fab_menu.close(true);
                LauncherShortcut.addMiPay(MainActivity.this);
                return true;
            }
        });
        FloatingActionButton fab_button3 = (FloatingActionButton)findViewById(R.id.fab_exp3);
        fab_button3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                fab_menu.close(true);
                if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q){
                    getCard(MainActivity.this);
                } else {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
                    } else {
                        getCard(MainActivity.this);
                    }
                }
            }
        });
        FloatingActionButton fab_button5 = (FloatingActionButton)findViewById(R.id.fab_online);
        fab_button5.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                fab_menu.close(true);
                openOnlineCard();
            }
        });
        fab_button5.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                fab_menu.close(true);
                LauncherShortcut.addOnlineCard(MainActivity.this);
                return true;
            }
        });
        FloatingActionButton fab_settings = (FloatingActionButton)findViewById(R.id.fab_settings);
        fab_settings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                fab_menu.close(true);
                Intent intent = new Intent(MainActivity.this, SettingsActivity.class);
                startActivity(intent);
            }
        });

        swipeRefresh = (SwipeRefreshLayout) findViewById(R.id.swipe_refresh);
        swipeRefresh.setColorSchemeResources(R.color.colorLty);
        swipeRefresh.setOnRefreshListener(new SwipeRefreshLayout.OnRefreshListener() {
            @Override
            public void onRefresh() {
                refreshCards();
            }
        });
        getTsm(MainActivity.this);

        /*注册广播*/
        localBroadcast = new LocalBroadcast();
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(Config.localAction);
        LocalBroadcastManager.getInstance(MainActivity.this).registerReceiver(localBroadcast, intentFilter);
        //参照 https://blog.csdn.net/look_Future/article/details/79672760


    }

    private class LocalBroadcast extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            initCardList();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        LocalBroadcastManager.getInstance(MainActivity.this).unregisterReceiver(localBroadcast);//解除注册广播
    }

    public void onChoosePicClick(View view) {
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q){
            //todo new choose
            openAlbum(NEW_SAF_CHOOSE_IMG);
        } else {
            if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            } else {
                openAlbum();
            }
        }
    }

    private void initCardList() {
        boolean allowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        if (!allowed) ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 3);
        com.hy.mipaycard.Utils.CardIO.task(this, () -> {
            List<Card> result = new ArrayList<>();
            if (allowed) {
                File dir = fileWork(this);
                com.hy.mipaycard.Utils.CardCache.mkdir(dir);
                File[] files = dir.listFiles();
                if (files != null) for (File f : files) {
                    if (f.isFile() && CardListProvider.getTypeForName(f.getName()).startsWith("image/"))
                        result.add(new Card(f));
                }
            }
            String saved = getSharedPreferences("data", MODE_PRIVATE).getString("uri", "");
            if (!saved.isEmpty() && Build.VERSION.SDK_INT >= 21) {
                DocumentFile tree = DocumentFile.fromTreeUri(this, Uri.parse(saved));
                if (tree != null && tree.canRead()) for (DocumentFile file : tree.listFiles()) {
                    String type = file.getType();
                    if (file.isFile() && type != null && type.startsWith("image/")) result.add(new Card(file));
                }
            }
            return result;
        }, items -> {
            cardList.clear();
            cardList.addAll(items);
            adapter.notifyDataSetChanged();
        }, text -> com.hy.mipaycard.Utils.CardIO.message(this, text));
    }

    private void  openAlbum(){
        openAlbum(0);
    }

    private void openAlbum(int requestCode){
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(intent,requestCode);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        switch (requestCode) {
            case 1:
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    openAlbum();
                } else {
                    Toast.makeText(MainActivity.this, "缺少必要权限", Toast.LENGTH_SHORT).show();
                }
                break;
            case 2:
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    getCard(MainActivity.this);
                } else {
                    Toast.makeText(MainActivity.this, "缺少必要权限", Toast.LENGTH_SHORT).show();
                }
                break;
            case 3:
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    LocalBroadcastManager.getInstance(MainActivity.this).sendBroadcast(new Intent(Config.localAction));//发送本地广播
                }
                break;
            case 4:
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    startActivity(new Intent(MainActivity.this, RoundImageActivity.class));
                } else {
                    Toast.makeText(MainActivity.this, "缺少必要权限", Toast.LENGTH_SHORT).show();
                }
                break;
            default:
        }
    }

    @SuppressLint("WrongConstant")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        //TODO
        if (resultCode == RESULT_OK ) {
            switch (requestCode) {
                case 0:
                    newSetCard(data);
                    break;
                case REQUEST_CODE_OPEN_DIRECTORY:

                    Uri uriTree = data.getData();
                    try {
                        SharedPreferences sharedPreferences = getSharedPreferences("data", Context.MODE_PRIVATE);
                        SharedPreferences.Editor editor = sharedPreferences.edit();
                        editor.putString("uri", uriTree.toString());
                        editor.apply();
                        final int takeFlags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        getContentResolver().takePersistableUriPermission(uriTree, takeFlags);
                        LocalBroadcastManager.getInstance(MainActivity.this).sendBroadcast(new Intent(Config.localAction));
                    } catch (Exception e){
                        e.printStackTrace();
                        Toast.makeText(this,"当前设备不支持",Toast.LENGTH_LONG).show();
                    }
                    //updateDatas(uriTree);
                    break;
                case NEW_SAF_CHOOSE_IMG:
                    //TODO
                    newSetCard(data);
                    break;
                default:
            }
        }
    }

    private void newSetCard(Intent data){
        if (data == null) return;
        importSelection(this, data.getData(), file -> {
            boolean header = pref.getInt("isUseNew", defaultSet) == 2;
            Intent next = new Intent(this, header ? SetCardImgActivity.class : BitmapCropActivity.class);
            next.putExtra(header ? Config.file_Path : Config.open_Crop, file.getPath());
            startActivity(next);
        });
    }

    public static void importSelection(android.app.Activity activity, Uri uri,
                                       com.hy.mipaycard.Utils.CardIO.Done<File> done) {
        com.hy.mipaycard.Utils.CardIO.task(activity, () -> com.hy.mipaycard.Utils.CardIO.importImage(activity, uri),
                done, message -> com.hy.mipaycard.Utils.CardIO.message(activity, message));
    }

    private void refreshCards() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    e.printStackTrace();
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        LocalBroadcastManager.getInstance(MainActivity.this).sendBroadcast(new Intent(Config.localAction));//发送本地广播
                        swipeRefresh.setRefreshing(false);
                    }
                });
            }
        }).start();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_toolbar,menu);
        //menu.add(0, 0, 0, "提交卡面适配");
        //menu.add(0, 1, 1, "提交在线卡面");
        menu.add(0, 2, 2,"关于");
        menu.add(0, 3, 3,"加群交流");
        //menu.add(0, 4, 4, "缓存信息");
        //menu.add(0, 5 , 5, "卡面设置方式");
        menu.add(0, 6, 6,"使用帮助");
        menu.add(0, 7, 7,"圆角图片");
        menu.add(0, 8, 8,"选择外部卡面目录");
        return true;
    }

    @SuppressLint("NonConstantResourceId")
    @Override
    public boolean onOptionsItemSelected(MenuItem item){
        switch (item.getItemId()) {
            case 0:
                startActivity(new Intent(MainActivity.this,EmailActivity.class));
                break;
            case 1:
                startActivity(new Intent(MainActivity.this, EmailOnlineActivity.class));
                break;
            case 2:
                showAboutDialog(MainActivity.this);
                break;
            case 3:
                if(!joinQQGroup(MainActivity.this,"N-A6occcPxGl_v-PEHCr3Hi0XwyQXyii")){
                    Toast.makeText(MainActivity.this,"请安装或升级QQ",Toast.LENGTH_LONG).show();
                }
                break;
            case R.id.main_menu_online_card:
                openOnlineCard();
                break;
            case 6:
                openBrowser(MainActivity.this,"https://github.com/gddhy/MiPayCard/blob/master/README.md",0xff24292d,false);
                break;
            case 7:
                if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q){
                    //TODO
                    //Toast.makeText(this,"未适配当前安卓版本",Toast.LENGTH_LONG).show();
                    startActivity(new Intent(MainActivity.this, RoundImageActivity.class));
                } else {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 4);
                    } else {
                        startActivity(new Intent(MainActivity.this, RoundImageActivity.class));
                    }
                }
                break;
            case 8:
                //TODO
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    try {
                        //部分官改ROM可能不支持
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        startActivityForResult(intent, REQUEST_CODE_OPEN_DIRECTORY);
                    } catch (Exception e){
                        e.printStackTrace();
                        Toast.makeText(this,"当前设备不支持",Toast.LENGTH_LONG).show();
                    }
                } else {
                    Toast.makeText(this,"该功能暂不支持当前安卓版本",Toast.LENGTH_LONG).show();
                }
                break;
            default:
                break;
        }
        return true;
    }

    private void openOnlineCard(){
        boolean b = pref.getBoolean("showToast",true);
        if (b){
            final CheckBox checkBox = new CheckBox(MainActivity.this);
            checkBox.setChecked(false);
            checkBox.setText("不再提醒");
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("流量提醒")
                    .setMessage("程序会直接联网加载图片原图，请注意流量消耗")
                    .setView(checkBox)
                    .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialogInterface, int i) {
                            editor = pref.edit();
                            editor.putBoolean("showToast",!checkBox.isChecked());
                            editor.apply();
                            startActivity(new Intent(MainActivity.this, OnlineCardActivity.class));
                        }
                    })
                    .setNegativeButton("取消",null)
                    .show();
        } else {
            startActivity(new Intent(MainActivity.this, OnlineCardActivity.class));
        }
    }

    public static void ref_media(Context context,File file){
        if(Build.VERSION.SDK_INT<Build.VERSION_CODES.Q)
            context.sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)));
    }


    public static Bitmap getBitmapFromUri(Context context, Uri uri) throws IOException {
        ParcelFileDescriptor parcelFileDescriptor =
                context.getContentResolver().openFileDescriptor(uri, "r");
        FileDescriptor fileDescriptor = parcelFileDescriptor.getFileDescriptor();
        Bitmap image = BitmapFactory.decodeFileDescriptor(fileDescriptor);
        parcelFileDescriptor.close();
        return image;
    }

    int Ti = 0;
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if(keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN){
            Timer timer = null;
            if(Ti<2){
                Ti++;
                timer = new Timer();
                timer.schedule(new TimerTask() {
                    @Override
                    public void run() {
                        Ti = 0;
                    }
                },6000);
            } else {
                if(!TestActivity.getTestActivityType(pref)){
                    TestActivity.changeTestActivityIcon(pref);
                }
                new AlertDialog.Builder(this)
                        .setIcon(R.mipmap.ic_launcher)
                        .setTitle("测试工具")
                        .setMessage("已添加测试工具桌面图标")
                        .setPositiveButton("打开", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialogInterface, int i) {
                                Intent intent = new Intent(MainActivity.this,TestActivity.class);
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT);
                                }
                                intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
                                startActivity(intent);
                            }
                        }).setNegativeButton("移除", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialogInterface, int i) {
                            TestActivity.changeTestActivityIcon(pref);
                        }
                    }).show();

                //Toast.makeText(this, "已"+(b?"添加":"移除")+"测试工具桌面图标", Toast.LENGTH_LONG).show();

            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
