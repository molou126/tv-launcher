package com.example.tvlauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.StatFs;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private View pageHome, pageMedia, pageCast, pageSettings;
    private View[] pages;
    private GridView appGrid;
    private ListView videoList;
    private LinearLayout dock;
    private ImageView wallpaperView;
    private Bitmap wallpaperBitmap;
    private TextView tvClock, tvDate, tvWeather, tvCastIp, tvSysInfo, tvNoVideo, tvDlnaStatus;
    private View tvStatus;

    private int current = 0;
    private final Handler handler = new Handler();

    // 壁纸自动重试：开机时网络可能还没就绪，失败后延迟重试直到成功
    private String wallUrl = null;
    private int wallRetry = 0;
    private boolean wallManual = false;
    private boolean wallLoaded = false; // 本轮是否已成功加载过壁纸
    private final Runnable wallRetryRun = new Runnable() {
        @Override
        public void run() {
            if (wallUrl != null) new WallpaperTask().execute(wallUrl);
        }
    };

    // 天气自动重试 + 本地缓存：开机网络未就绪时等网络/重试
    private int weatherRetry = 0;
    private boolean weatherLoaded = false;
    private final Runnable weatherRetryRun = new Runnable() {
        @Override
        public void run() {
            new WeatherTask().execute();
        }
    };

    // 网络就绪广播：网络一通就补刷天气和壁纸
    private android.content.BroadcastReceiver netReceiver;
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 30000);
        }
    };

    private final String[] cityNames = {
            "安庆", "合肥", "北京", "上海", "广州", "深圳", "杭州", "南京",
            "武汉", "成都", "重庆", "西安", "长沙", "郑州", "济南", "青岛",
            "福州", "厦门", "昆明", "贵阳", "南宁", "海口", "天津", "苏州"
    };
    private int cityIndex = 0;

    private static final String PREF_WALL = "tvlauncher_wall";
    private static final String KEY_WALL_URL = "wall_url";
    private static final String KEY_CITY = "weather_city";
    private static final String KEY_BOOT = "boot_launch";
    private static final String KEY_WEATHER_CACHE = "weather_cache";
    private static final String DEFAULT_WALL =
            "http://images.unsplash.com/photo-1500534314209-a25ddb2bd429?w=1920&q=80";
    private static final String[] WALL_NAMES = {
            "山谷晨光（Unsplash）", "雾林（Unsplash）", "林间小径（Unsplash）",
            "群山日出（Unsplash）", "星空山脉（Unsplash）", "海滩（Unsplash）",
            "湖光山色（Pexels）", "星空（Pixabay）"
    };
    private static final String[] WALL_URLS = {
            "http://images.unsplash.com/photo-1500534314209-a25ddb2bd429?w=1920&q=80",
            "http://images.unsplash.com/photo-1470071459604-3b5ec3a7fe05?w=1920&q=80",
            "http://images.unsplash.com/photo-1441974231531-c6227db76b6e?w=1920&q=80",
            "http://images.unsplash.com/photo-1469474968028-56623f02e42e?w=1920&q=80",
            "http://images.unsplash.com/photo-1519681393784-d120267933ba?w=1920&q=80",
            "http://images.unsplash.com/photo-1507525428034-b723cf961d3e?w=1920&q=80",
            "http://images.pexels.com/photos/417074/pexels-photo-417074.jpeg?w=1920",
            "http://cdn.pixabay.com/photo/2016/11/29/05/45/astronomy-1867616_1280.jpg"
    };

    private final List<AppInfo> apps = new ArrayList<AppInfo>();
    private final List<VideoInfo> videos = new ArrayList<VideoInfo>();

    static class AppInfo {
        String label, pkg, cls;
        Drawable icon;
    }

    // 应用坞条目：勾选时保存 pkg|中文名|启动类|图标PNG(Base64)，渲染不再依赖系统反查
    static class DockEntry {
        String pkg, label, cls;
        Drawable icon;
    }

    static class VideoInfo {
        String title, path;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        pageHome = findViewById(R.id.pageHome);
        pageMedia = findViewById(R.id.pageMedia);
        pageCast = findViewById(R.id.pageCast);
        pageSettings = findViewById(R.id.pageSettings);
        appGrid = (GridView) findViewById(R.id.appGrid);
        videoList = (ListView) findViewById(R.id.videoList);
        dock = (LinearLayout) findViewById(R.id.dock);
        wallpaperView = (ImageView) findViewById(R.id.wallpaper);

        tvClock = (TextView) findViewById(R.id.tvClock);
        tvDate = (TextView) findViewById(R.id.tvDate);
        tvWeather = (TextView) findViewById(R.id.tvWeather);
        tvStatus = findViewById(R.id.tvStatus);
        tvCastIp = (TextView) findViewById(R.id.tvCastIp);
        tvDlnaStatus = (TextView) findViewById(R.id.tvDlnaStatus);
        tvSysInfo = (TextView) findViewById(R.id.tvSysInfo);
        tvNoVideo = (TextView) findViewById(R.id.tvNoVideo);

        pages = new View[]{pageHome, appGrid, pageMedia, pageCast, pageSettings};

        appGrid.setAdapter(new AppAdapter(this, apps));
        appGrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                launchApp(apps.get(position));
            }
        });

        videoList.setAdapter(new VideoAdapter(this, videos));
        videoList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                VideoInfo v = videos.get(position);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.fromFile(new File(v.path)), "video/*");
                try {
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "没有可用的视频播放器", Toast.LENGTH_SHORT).show();
                }
            }
        });

        tvWeather.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showCityDialog(); }
        });
        // 左右键换城容易误操作：改为聚焦时高亮，按确认键弹出城市列表再选
        tvWeather.setFocusable(true);
        tvWeather.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean focused) {
                float s = focused ? 1.08f : 1.0f;
                v.animate().scaleX(s).scaleY(s).setDuration(120);
                v.setBackgroundColor(focused ? 0x2AFFFFFF : 0x00000000);
            }
        });

        tvStatus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("功能")
                        .setItems(new CharSequence[]{"影视", "投屏", "设置", "全部应用", "更换壁纸",
                                        "应用坞管理", "退出桌面"},
                                new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface d, int which) {
                                        switch (which) {
                                            case 0: switchPage(2); break;
                                            case 1: switchPage(3); break;
                                            case 2: switchPage(4); break;
                                            case 3: switchPage(1); break;
                                            case 4: showWallpaperDialog(); break;
                                            case 5: showDockManager(); break;
                                            case 6: showExitDesktop(); break;
                                        }
                                    }
                                })
                        .show();
            }
        });

        ((Button) findViewById(R.id.btnWifiDisplay)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("投屏方式说明")
                        .setMessage(
                                "本机 DLNA 接收端已启动，支持推送视频。\n"
                                + "手机装 BubbleUPnP、VLC、nPlayer 等，选择本设备后推送视频链接即可播放。\n\n"
                                + "手机屏幕镜像走 Miracast 或私有协议，属系统级功能，本机无此入口，"
                                + "DLNA 无法实现屏幕镜像。如需镜像，请安装乐播投屏等接收端 App。")
                        .setPositiveButton("知道了", null)
                        .show();
            }
        });

        ((Button) findViewById(R.id.btnCastApp)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] candidates = {"com.hpplay.happyplay.aw", "com.hpplay.sdk.sink"};
                PackageManager pm = getPackageManager();
                for (String pkg : candidates) {
                    Intent i = pm.getLaunchIntentForPackage(pkg);
                    if (i != null) {
                        startActivity(i);
                        return;
                    }
                }
                Toast.makeText(MainActivity.this, "未检测到乐播投屏，本机已内置 DLNA 接收端", Toast.LENGTH_LONG).show();
            }
        });

        ((Button) findViewById(R.id.btnWifi)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); }
        });
        ((Button) findViewById(R.id.btnBluetooth)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
        });
        ((Button) findViewById(R.id.btnApps)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { switchPage(1); }
        });
        ((Button) findViewById(R.id.btnDefaultHome)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showHomeHelp(); }
        });
        ((Button) findViewById(R.id.btnBoot)).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = getSharedPreferences(PREF_WALL, MODE_PRIVATE).getBoolean(KEY_BOOT, true);
                getSharedPreferences(PREF_WALL, MODE_PRIVATE).edit().putBoolean(KEY_BOOT, !on).commit();
                updateBootButton();
                Toast.makeText(MainActivity.this, !on ? "开机自启已开启" : "开机自启已关闭", Toast.LENGTH_SHORT).show();
            }
        });

        loadApps();
        buildDock();
        loadVideos();
        showSysInfo();
        updateClock();
        updateBootButton();
        handler.postDelayed(clockTick, 30000);

        // 先用本地缓存立即显示上次的天气/壁纸，网络就绪后再刷新
        String cachedWeather = getSharedPreferences(PREF_WALL, MODE_PRIVATE)
                .getString(KEY_WEATHER_CACHE, "");
        if (cachedWeather.length() > 0) tvWeather.setText(cachedWeather);
        new WeatherTask().execute();

        String savedWall = getSharedPreferences(PREF_WALL, MODE_PRIVATE)
                .getString(KEY_WALL_URL, "");
        Bitmap cachedWall = loadCachedWallpaper();
        if (cachedWall != null) {
            wallpaperBitmap = cachedWall;
            wallpaperView.setImageBitmap(cachedWall);
        }
        applyWallpaper(savedWall.length() > 0 ? savedWall : DEFAULT_WALL, false);

        // 网络就绪广播：开机网络慢时，网络一通自动补刷天气与壁纸
        netReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                try {
                    android.net.NetworkInfo ni = ((android.net.ConnectivityManager)
                            getSystemService(Context.CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
                    if (ni == null || !ni.isConnected()) return;
                } catch (Exception e) {
                    return;
                }
                if (!weatherLoaded) new WeatherTask().execute();
                if (!wallLoaded) applyWallpaper(wallUrl != null ? wallUrl
                        : getSharedPreferences(PREF_WALL, MODE_PRIVATE)
                        .getString(KEY_WALL_URL, DEFAULT_WALL), false);
            }
        };
        android.content.IntentFilter netFilter =
                new android.content.IntentFilter("android.net.conn.CONNECTIVITY_CHANGE");
        registerReceiver(netReceiver, netFilter);

        startService(new Intent(this, DlnaService.class));
        switchPage(0);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(wallRetryRun);
        handler.removeCallbacks(weatherRetryRun);
        if (netReceiver != null) {
            try { unregisterReceiver(netReceiver); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (current != 0) switchPage(0);
    }

    private void launchApp(AppInfo app) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setClassName(app.pkg, app.cls);
        // 关键：桌面启动应用必须带 NEW_TASK，否则目标 Activity 会进入桌面任务栈，
        // 部分应用（如当贝市场）检测到后会直接退出，导致“打不开”。
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                Intent alt = getPackageManager().getLaunchIntentForPackage(app.pkg);
                if (alt != null) {
                    alt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(alt);
                    return;
                }
            } catch (Exception ignored) {
            }
            Toast.makeText(this, "应用启动失败", Toast.LENGTH_SHORT).show();
        }
    }

    private String currentCity() {
        return getSharedPreferences(PREF_WALL, MODE_PRIVATE).getString(KEY_CITY, "安庆");
    }

    private void saveCity(String city) {
        getSharedPreferences(PREF_WALL, MODE_PRIVATE).edit().putString(KEY_CITY, city).commit();
        tvWeather.setText(city + " 天气获取中…");
        new WeatherTask().execute();
    }

    private void showCityDialog() {
        final CharSequence[] items = new CharSequence[cityNames.length + 1];
        for (int i = 0; i < cityNames.length; i++) items[i] = cityNames[i];
        items[cityNames.length] = "自定义城市…";
        new AlertDialog.Builder(this)
                .setTitle("选择城市（当前：" + currentCity() + "）")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which < cityNames.length) {
                            saveCity(cityNames[which]);
                        } else {
                            showCustomCityDialog();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCustomCityDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("输入城市名，如 安庆 或 Hefei");
        new AlertDialog.Builder(this)
                .setTitle("自定义城市")
                .setView(input)
                .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String c = input.getText().toString().trim();
                        if (c.length() > 0) saveCity(c);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private AppInfo findApp(String pkg) {
        for (AppInfo a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    // 解析应用坞配置：新格式 pkg|label|cls；兼容旧格式纯 pkg。
    // label 优先用保存的中文名；缺了再用系统 ApplicationInfo 兜底（不依赖 LAUNCHER 扫描）。
    private List<DockEntry> dockEntries() {
        List<DockEntry> l = new ArrayList<DockEntry>();
        String saved = getSharedPreferences(PickerActivity.PREF, MODE_PRIVATE)
                .getString(PickerActivity.KEY_DOCK_APPS, "");
        PackageManager pm = getPackageManager();
        for (String item : saved.split(",")) {
            if (item.trim().length() == 0) continue;
            String[] parts = item.split("\\|");
            DockEntry e = new DockEntry();
            e.pkg = parts[0].trim();
            if (e.pkg.length() == 0) continue;
            if (parts.length >= 2) e.label = parts[1];
            if (parts.length >= 3) e.cls = parts[2];
            if (parts.length >= 4 && parts[3].length() > 0) {
                try {
                    byte[] data = android.util.Base64.decode(parts[3], android.util.Base64.NO_WRAP);
                    android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
                    if (bmp != null) {
                        e.icon = new android.graphics.drawable.BitmapDrawable(getResources(), bmp);
                    }
                } catch (Exception ignored) {
                }
            }
            AppInfo a = findApp(e.pkg);
            if (e.label == null || e.label.trim().length() == 0) {
                if (a != null) {
                    e.label = a.label;
                } else {
                    try {
                        e.label = pm.getApplicationInfo(e.pkg, 0).loadLabel(pm).toString();
                    } catch (Exception ex) {
                        e.label = e.pkg;
                    }
                }
            }
            if ((e.cls == null || e.cls.trim().length() == 0) && a != null) e.cls = a.cls;
            l.add(e);
        }
        return l;
    }

    private String encodeEntry(DockEntry e) {
        String label = e.label == null ? "" : e.label.replace('|', '｜').replace(',', '，');
        String cls = e.cls == null ? "" : e.cls.replace('|', '｜').replace(',', '，');
        return e.pkg + "|" + label + "|" + cls;
    }

    private void saveDockEntries(List<DockEntry> list) {
        StringBuilder sb = new StringBuilder();
        for (DockEntry e : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(encodeEntry(e));
        }
        getSharedPreferences(PickerActivity.PREF, MODE_PRIVATE)
                .edit().putString(PickerActivity.KEY_DOCK_APPS, sb.toString()).commit();
        buildDock();
    }

    // 图标：优先用勾选时保存的图标，再查实时扫描列表，最后用启动类/应用图标兜底
    private Drawable dockIcon(DockEntry e) {
        if (e.icon != null) return e.icon;
        AppInfo a = findApp(e.pkg);
        if (a != null && a.icon != null) return a.icon;
        PackageManager pm = getPackageManager();
        if (e.cls != null && e.cls.length() > 0) {
            try {
                Drawable d = pm.getActivityInfo(
                        new android.content.ComponentName(e.pkg, e.cls), 0).loadIcon(pm);
                if (d != null) return d;
            } catch (Exception ignored) {
            }
        }
        try {
            Drawable d = pm.getApplicationIcon(e.pkg);
            if (d != null) return d;
        } catch (Exception ignored) {
        }
        return getResources().getDrawable(android.R.drawable.sym_def_app_icon);
    }

    private void launchEntry(DockEntry e) {
        PackageManager pm = getPackageManager();
        if (e.cls != null && e.cls.length() > 0) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(e.pkg, e.cls);
                i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        Intent alt = pm.getLaunchIntentForPackage(e.pkg);
        if (alt != null) {
            alt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(alt);
            return;
        }
        AppInfo a = findApp(e.pkg);
        if (a != null) { launchApp(a); return; }
        Toast.makeText(this, "应用启动失败", Toast.LENGTH_SHORT).show();
    }

    private void showDockManager() {
        final List<DockEntry> list = dockEntries();
        if (list.isEmpty()) {
            Toast.makeText(this, "应用坞为空，先按＋号添加应用", Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] names = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = (i + 1) + ". " + list.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle("应用坞管理（选择应用进行操作）")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        showDockAppMenu(which);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showDockAppMenu(final int idx) {
        final List<DockEntry> list = dockEntries();
        if (idx < 0 || idx >= list.size()) return;
        new AlertDialog.Builder(this)
                .setTitle(list.get(idx).label)
                .setItems(new CharSequence[]{"上移", "下移", "移除", "打开"},
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int which) {
                                List<DockEntry> l = dockEntries();
                                if (which == 0 && idx > 0) {
                                    DockEntry t = l.get(idx - 1);
                                    l.set(idx - 1, l.get(idx));
                                    l.set(idx, t);
                                    saveDockEntries(l);
                                } else if (which == 1 && idx < l.size() - 1) {
                                    DockEntry t = l.get(idx + 1);
                                    l.set(idx + 1, l.get(idx));
                                    l.set(idx, t);
                                    saveDockEntries(l);
                                } else if (which == 2) {
                                    l.remove(idx);
                                    saveDockEntries(l);
                                    Toast.makeText(MainActivity.this, "已移除", Toast.LENGTH_SHORT).show();
                                } else if (which == 3) {
                                    launchEntry(l.get(idx));
                                }
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showExitDesktop() {
        PackageManager pm = getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> list = pm.queryIntentActivities(home, 0);
        final List<ResolveInfo> others = new ArrayList<ResolveInfo>();
        List<String> names = new ArrayList<String>();
        for (ResolveInfo ri : list) {
            if ("com.example.tvlauncher".equals(ri.activityInfo.packageName)) continue;
            others.add(ri);
            names.add(ri.loadLabel(pm).toString());
        }
        if (others.isEmpty()) {
            Toast.makeText(this, "未找到其他桌面", Toast.LENGTH_SHORT).show();
            return;
        }
        final CharSequence[] items = names.toArray(new CharSequence[names.size()]);
        new AlertDialog.Builder(this)
                .setTitle("退出桌面：选择要打开的桌面")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        ResolveInfo ri = others.get(which);
                        Intent i = new Intent(Intent.ACTION_MAIN);
                        i.addCategory(Intent.CATEGORY_HOME);
                        i.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            startActivity(i);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "启动失败", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateBootButton() {
        boolean on = getSharedPreferences(PREF_WALL, MODE_PRIVATE).getBoolean(KEY_BOOT, true);
        ((Button) findViewById(R.id.btnBoot)).setText(on ? "开机自启：开" : "开机自启：关");
    }

    private void switchPage(int idx) {
        current = idx;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        // 不再强制把焦点给 dock 第一项，避免回主页时误按 OK 打开第一个应用
    }

    private View makeDockItem(String name, Drawable icon, final Runnable action) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_dock, dock, false);
        ((ImageView) v.findViewById(R.id.dockIcon)).setImageDrawable(icon);
        ((TextView) v.findViewById(R.id.dockName)).setText(name);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        int gap = (int) (10 * getResources().getDisplayMetrics().density);
        lp.setMargins(gap, 0, gap, 0);
        v.setLayoutParams(lp);
        v.setFocusable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View widget) { action.run(); }
        });
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View widget, boolean focused) {
                float s = focused ? 1.12f : 1.0f;
                widget.animate().scaleX(s).scaleY(s).setDuration(120);
            }
        });
        return v;
    }

    private void buildDock() {
        dock.removeAllViews();
        String saved = getSharedPreferences(PickerActivity.PREF, MODE_PRIVATE)
                .getString(PickerActivity.KEY_DOCK_APPS, "");
        boolean hasConfig = saved.trim().length() > 0;
        List<DockEntry> entries = dockEntries();

        int added = 0;
        for (final DockEntry e : entries) {
            dock.addView(makeDockItem(e.label, dockIcon(e), new Runnable() {
                @Override public void run() { launchEntry(e); }
            }));
            added++;
            if (added >= PickerActivity.MAX_DOCK) break;
        }
        // 只有从未配置过才给默认推荐；配置过但解析失败时不再乱显示无关应用
        if (added == 0 && !hasConfig) {
            for (int i = 0; i < Math.min(apps.size(), PickerActivity.MAX_DOCK); i++) {
                final AppInfo app = apps.get(i);
                dock.addView(makeDockItem(app.label, app.icon, new Runnable() {
                    @Override public void run() { launchApp(app); }
                }));
            }
        }

        dock.addView(makeDockItem("＋", getResources().getDrawable(android.R.drawable.ic_menu_add),
                new Runnable() {
                    @Override public void run() {
                        startActivityForResult(new Intent(MainActivity.this, PickerActivity.class), 1001);
                    }
                }));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1001 && resultCode == RESULT_OK) {
            buildDock();
        }
    }

    private void updateClock() {
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.CHINA);
        SimpleDateFormat date = new SimpleDateFormat("M月d日  E", Locale.CHINA);
        tvClock.setText(time.format(new Date()));
        tvDate.setText(date.format(new Date()));
    }

    private String localIp() {
        WifiManager wm = (WifiManager) getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return "未连接 Wi-Fi";
        WifiInfo wi = wm.getConnectionInfo();
        if (wi == null) return "未连接 Wi-Fi";
        int ip = wi.getIpAddress();
        if (ip == 0) return "未连接 Wi-Fi";
        return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
    }

    private void showSysInfo() {
        String ip = localIp();
        tvCastIp.setText("本机 IP：" + ip);
        tvDlnaStatus.setText("DLNA 接收端已启动 · " + ip);

        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getMetrics(dm);
        long availMb = 0;
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            availMb = (long) sf.getAvailableBlocks() * sf.getBlockSize() / 1024 / 1024;
        } catch (Exception ignored) {
        }

        StringBuilder sb = new StringBuilder();
        sb.append("型号：").append(Build.MODEL).append("\n");
        sb.append("Android：").append(Build.VERSION.RELEASE).append("\n");
        sb.append("分辨率：").append(dm.widthPixels).append(" x ").append(dm.heightPixels).append("\n");
        sb.append("可用存储：").append(availMb).append(" MB\n");
        sb.append("IP：").append(ip).append("\n");
        sb.append("桌面版本：2.0");
        tvSysInfo.setText(sb.toString());
    }

    private void loadApps() {
        apps.clear();
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if ("com.example.tvlauncher".equals(pkg)) continue;
            AppInfo a = new AppInfo();
            a.label = ri.loadLabel(pm).toString();
            a.icon = ri.loadIcon(pm);
            a.pkg = pkg;
            a.cls = ri.activityInfo.name;
            apps.add(a);
        }
        Collections.sort(apps, new Comparator<AppInfo>() {
            @Override
            public int compare(AppInfo a, AppInfo b) { return a.label.compareTo(b.label); }
        });
        if (appGrid.getAdapter() != null) ((BaseAdapter) appGrid.getAdapter()).notifyDataSetChanged();
    }

    private void loadVideos() {
        videos.clear();
        String[] proj = {MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE, MediaStore.Video.Media.DATA};
        try {
            android.database.Cursor c = getContentResolver().query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                    MediaStore.Video.Media.TITLE);
            if (c != null) {
                int titleIdx = c.getColumnIndex(MediaStore.Video.Media.TITLE);
                int dataIdx = c.getColumnIndex(MediaStore.Video.Media.DATA);
                while (c.moveToNext()) {
                    VideoInfo v = new VideoInfo();
                    v.title = titleIdx >= 0 ? c.getString(titleIdx) : "视频";
                    v.path = dataIdx >= 0 ? c.getString(dataIdx) : "";
                    if (v.path != null && v.path.length() > 0) videos.add(v);
                }
                c.close();
            }
        } catch (Exception ignored) {
        }
        tvNoVideo.setVisibility(videos.isEmpty() ? View.VISIBLE : View.GONE);
        if (videoList.getAdapter() != null) ((BaseAdapter) videoList.getAdapter()).notifyDataSetChanged();
    }

    private void showWallpaperDialog() {
        CharSequence[] items = new CharSequence[WALL_NAMES.length + 3];
        System.arraycopy(WALL_NAMES, 0, items, 0, WALL_NAMES.length);
        items[WALL_NAMES.length] = "自定义图片链接…";
        items[WALL_NAMES.length + 1] = "去哪里找壁纸（网站说明）";
        items[WALL_NAMES.length + 2] = "恢复默认壁纸";

        new AlertDialog.Builder(this)
                .setTitle("更换壁纸（图片从网络读取）")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which < WALL_NAMES.length) {
                            applyWallpaper(WALL_URLS[which], true);
                        } else if (which == WALL_NAMES.length) {
                            showCustomWallpaperDialog();
                        } else if (which == WALL_NAMES.length + 1) {
                            showWallpaperSites();
                        } else {
                            applyWallpaper(DEFAULT_WALL, true);
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCustomWallpaperDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        input.setHint("粘贴图片直链，如 http://.../wallpaper.jpg");
        input.setText(getSharedPreferences(PREF_WALL, MODE_PRIVATE).getString(KEY_WALL_URL, ""));
        new AlertDialog.Builder(this)
                .setTitle("自定义壁纸链接")
                .setMessage("只填写图片直链（以 .jpg / .png / .jpeg 结尾或带图片参数）。\n"
                        + "4.4 系统建议用 http 链接，https 可能连接失败。\n"
                        + "图片不会下载到本机保存，只在桌面显示。")
                .setView(input)
                .setPositiveButton("应用", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String url = input.getText().toString().trim();
                        if (url.length() == 0) {
                            Toast.makeText(MainActivity.this, "链接为空", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!url.startsWith("http://") && !url.startsWith("https://")) {
                            url = "http://" + url;
                        }
                        applyWallpaper(url, true);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showWallpaperSites() {
        new AlertDialog.Builder(this)
                .setTitle("壁纸网站（复制图片直链）")
                .setMessage(
                        "推荐（免费可商用，打开图片 → 右键复制图片地址）：\n"
                        + "1 Unsplash  https://unsplash.com\n"
                        + "2 Pexels    https://www.pexels.com\n"
                        + "3 Pixabay   https://pixabay.com（支持中文搜索）\n"
                        + "4 彼岸图网   https://pic.netbian.com\n"
                        + "5 Wallhaven https://wallhaven.cc\n\n"
                        + "拿到链接后选“自定义图片链接”粘贴。\n"
                        + "注意：部分站点给的是网页地址不是图片直链，需点开大图取地址；"
                        + "https 链接在 4.4 可能加载失败。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private void applyWallpaper(String url, boolean save) {
        if (save) {
            getSharedPreferences(PREF_WALL, MODE_PRIVATE).edit().putString(KEY_WALL_URL, url).commit();
        }
        handler.removeCallbacks(wallRetryRun);
        wallUrl = url;
        wallRetry = 0;
        wallManual = save;
        new WallpaperTask().execute(url);
    }

    private class WallpaperTask extends AsyncTask<String, Void, Bitmap> {
        @Override
        protected Bitmap doInBackground(String... params) {
            HttpURLConnection conn = null;
            try {
                String url = params[0];
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(12000);
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.4)");
                InputStream is = conn.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = is.read(buf)) != -1) {
                    total += n;
                    if (total > 12 * 1024 * 1024) break;
                    bos.write(buf, 0, n);
                }
                is.close();
                byte[] data = bos.toByteArray();
                bos.close();

                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getMetrics(dm);
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > dm.widthPixels * 2
                        || bounds.outHeight / sample > dm.heightPixels * 2) {
                    sample *= 2;
                }
                BitmapFactory.Options opt = new BitmapFactory.Options();
                opt.inSampleSize = sample;
                return BitmapFactory.decodeByteArray(data, 0, data.length, opt);
            } catch (Exception e) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        @Override
        protected void onPostExecute(Bitmap bmp) {
            if (bmp == null) {
                // 失败自动重试：前4次每10秒一次，之后每30秒一次，最多8次；
                // 自动重试期间静默，手动换壁纸失败才提示
                if (wallRetry < 8) {
                    wallRetry++;
                    if (wallManual && wallRetry == 1) {
                        Toast.makeText(MainActivity.this, "壁纸加载失败，稍后自动重试", Toast.LENGTH_SHORT).show();
                    }
                    handler.postDelayed(wallRetryRun, wallRetry <= 4 ? 10000 : 30000);
                } else if (wallManual) {
                    Toast.makeText(MainActivity.this, "壁纸加载失败：链接不可用或网络不可达", Toast.LENGTH_LONG).show();
                }
                return;
            }
            wallRetry = 0;
            wallLoaded = true;
            if (wallpaperBitmap != null) wallpaperBitmap.recycle();
            wallpaperBitmap = bmp;
            wallpaperView.setImageBitmap(bmp);
            saveCachedWallpaper(bmp);
        }
    }

    // 壁纸本地缓存：启动时先显示上次的壁纸，网络就绪后再刷新
    private Bitmap loadCachedWallpaper() {
        try {
            File f = new File(getFilesDir(), "wall_cache.jpg");
            if (f.exists() && f.length() > 0) {
                Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (b != null) return b;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void saveCachedWallpaper(Bitmap bmp) {
        try {
            File f = new File(getFilesDir(), "wall_cache.jpg");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
            fos.close();
        } catch (Exception ignored) {
        }
    }

    private void showHomeHelp() {
        new AlertDialog.Builder(this)
                .setTitle("设为默认桌面")
                .setMessage("方案一（推荐）：按遥控器“主页”键 → 勾选“悦盒桌面” → 选“总是”。\n\n方案二（电脑 adb）：\nadb shell pm set-home-activity com.example.tvlauncher/com.example.tvlauncher.MainActivity\n若提示命令不存在，请改用方案一。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private class AppAdapter extends BaseAdapter {
        private final Context ctx;
        private final List<AppInfo> data;
        AppAdapter(Context c, List<AppInfo> d) { ctx = c; data = d; }

        @Override public int getCount() { return data.size(); }
        @Override public Object getItem(int p) { return data.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int p, View convert, ViewGroup parent) {
            View v = convert;
            ViewHolder h;
            if (v == null) {
                v = LayoutInflater.from(ctx).inflate(R.layout.item_app, parent, false);
                h = new ViewHolder();
                h.icon = (ImageView) v.findViewById(R.id.appIcon);
                h.name = (TextView) v.findViewById(R.id.appName);
                v.setTag(h);
            } else {
                h = (ViewHolder) v.getTag();
            }
            AppInfo a = data.get(p);
            h.icon.setImageDrawable(a.icon);
            h.name.setText(a.label);
            return v;
        }
    }

    static class ViewHolder {
        ImageView icon;
        TextView name;
    }

    private class VideoAdapter extends BaseAdapter {
        private final Context ctx;
        private final List<VideoInfo> data;
        VideoAdapter(Context c, List<VideoInfo> d) { ctx = c; data = d; }

        @Override public int getCount() { return data.size(); }
        @Override public Object getItem(int p) { return data.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int p, View convert, ViewGroup parent) {
            TextView v = (TextView) convert;
            if (v == null) {
                v = (TextView) LayoutInflater.from(ctx).inflate(R.layout.item_video, parent, false);
            }
            v.setText(data.get(p).title);
            return v;
        }
    }

    private class WeatherTask extends AsyncTask<Void, Void, String> {
        @Override
        protected String doInBackground(Void... params) {
            HttpURLConnection conn = null;
            try {
                String city = currentCity();
                String url = "http://wttr.in/" + URLEncoder.encode(city, "UTF-8") + "?format=j1";
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestMethod("GET");
                InputStream is = conn.getInputStream();
                BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                JSONObject j = new JSONObject(sb.toString());
                JSONObject cur = j.getJSONArray("current_condition").getJSONObject(0);
                String temp = cur.getString("temp_C");
                String desc = cur.getJSONArray("weatherDesc").getJSONObject(0).getString("value");
                JSONObject today = j.getJSONArray("weather").getJSONObject(0);
                String max = today.getString("maxtempC");
                String min = today.getString("mintempC");
                return temp + "° " + city + " · " + toChinese(desc) + " · 最高" + max + "° 最低" + min + "°";
            } catch (Exception e) {
                return "天气暂不可用（点击切换城市）";
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        @Override
        protected void onPostExecute(String result) {
            boolean ok = result != null && !result.startsWith("天气暂不可用");
            if (ok) {
                weatherLoaded = true;
                weatherRetry = 0;
                tvWeather.setText(result);
                getSharedPreferences(PREF_WALL, MODE_PRIVATE).edit()
                        .putString(KEY_WEATHER_CACHE, result).commit();
            } else {
                // 失败自动重试：前4次每10秒，之后每30秒，最多8次
                if (weatherRetry < 8) {
                    weatherRetry++;
                    handler.postDelayed(weatherRetryRun, weatherRetry <= 4 ? 10000 : 30000);
                }
                // 有缓存就保留缓存显示，不打扰；没缓存才显示提示
                String cached = getSharedPreferences(PREF_WALL, MODE_PRIVATE)
                        .getString(KEY_WEATHER_CACHE, "");
                if (cached.length() == 0) tvWeather.setText(result);
            }
        }
    }

    private static String toChinese(String en) {
        String s = en.toLowerCase(Locale.US);
        if (s.contains("sunny") || s.contains("clear")) return "晴";
        if (s.contains("partly cloudy")) return "多云";
        if (s.contains("cloudy") || s.contains("overcast")) return "阴";
        if (s.contains("rain") || s.contains("drizzle")) return "雨";
        if (s.contains("snow")) return "雪";
        if (s.contains("mist") || s.contains("fog")) return "雾";
        if (s.contains("thunder")) return "雷阵雨";
        return en;
    }
}
