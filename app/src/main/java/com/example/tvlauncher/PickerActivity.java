package com.example.tvlauncher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Base64;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class PickerActivity extends Activity {

    public static final String PREF = "launcher_prefs";
    public static final String KEY_DOCK_APPS = "dock_apps";
    public static final int MAX_DOCK = 5;

    private final List<AppItem> apps = new ArrayList<AppItem>();
    // 用 List 保持用户勾选顺序，应用坞按此顺序展示
    private final List<String> selected = new ArrayList<String>();

    static class AppItem {
        String label, pkg, cls;
        android.graphics.drawable.Drawable icon;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_picker);

        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        String saved = sp.getString(KEY_DOCK_APPS, "");
        // 兼容两种格式：新格式 pkg|label|cls、旧格式纯 pkg，取首段为包名
        for (String item : saved.split(",")) {
            if (item.trim().length() == 0) continue;
            String pkg = item.split("\\|")[0].trim();
            if (pkg.length() > 0 && !selected.contains(pkg)) selected.add(pkg);
        }

        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if ("com.example.tvlauncher".equals(pkg)) continue;
            AppItem a = new AppItem();
            a.label = ri.loadLabel(pm).toString();
            a.icon = ri.loadIcon(pm);
            a.pkg = pkg;
            a.cls = ri.activityInfo.name;
            apps.add(a);
        }
        Collections.sort(apps, new Comparator<AppItem>() {
            @Override
            public int compare(AppItem a, AppItem b) { return a.label.compareTo(b.label); }
        });

        final AppAdapter adapter = new AppAdapter(this);
        ListView lv = (ListView) findViewById(R.id.pickerList);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                String pkg = apps.get(position).pkg;
                if (selected.contains(pkg)) {
                    selected.remove(pkg);
                } else {
                    if (selected.size() >= MAX_DOCK) {
                        Toast.makeText(PickerActivity.this, "最多选择 " + MAX_DOCK + " 个应用", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    selected.add(pkg);
                }
                adapter.notifyDataSetChanged();
            }
        });
        if (apps.size() > 0) findViewById(R.id.pickerList).requestFocus();
    }

    // 保存为 pkg|中文名|启动类|图标PNG(Base64)，桌面渲染时直接用，不依赖系统反查
    @Override
    public void onBackPressed() {
        PackageManager pm = getPackageManager();
        StringBuilder sb = new StringBuilder();
        for (String pkg : selected) {
            String label = null, cls = null, iconB64 = "";
            for (AppItem a : apps) {
                if (a.pkg.equals(pkg)) {
                    label = a.label;
                    cls = a.cls;
                    iconB64 = encodeIcon(a.icon);
                    break;
                }
            }
            if (label == null || label.length() == 0) {
                try {
                    label = pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
                } catch (Exception e) {
                    label = pkg;
                }
            }
            if (cls == null || cls.length() == 0) {
                try {
                    Intent li = pm.getLaunchIntentForPackage(pkg);
                    if (li != null && li.getComponent() != null) {
                        cls = li.getComponent().getClassName();
                    }
                } catch (Exception e) {
                    cls = null;
                }
            }
            if (sb.length() > 0) sb.append(',');
            sb.append(pkg).append('|')
              .append(safe(label)).append('|')
              .append(cls == null ? "" : safe(cls)).append('|')
              .append(iconB64);
        }
        getSharedPreferences(PREF, MODE_PRIVATE).edit().putString(KEY_DOCK_APPS, sb.toString()).commit();
        setResult(RESULT_OK);
        super.onBackPressed();
    }

    // 图标转 96x96 PNG 再 Base64，桌面直接还原显示
    private static String encodeIcon(Drawable d) {
        if (d == null) return "";
        try {
            int size = 96;
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(bmp);
            d.setBounds(0, 0, size, size);
            d.draw(c);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos);
            bmp.recycle();
            byte[] bytes = bos.toByteArray();
            bos.close();
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private static String safe(String s) {
        return s.replace('|', '｜').replace(',', '，');
    }

    private class AppAdapter extends BaseAdapter {
        private final Context ctx;

        AppAdapter(Context c) { ctx = c; }

        @Override public int getCount() { return apps.size(); }
        @Override public Object getItem(int p) { return apps.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int p, View convert, ViewGroup parent) {
            View v = convert;
            ViewHolder h;
            if (v == null) {
                v = LayoutInflater.from(ctx).inflate(R.layout.item_picker, parent, false);
                h = new ViewHolder();
                h.icon = (ImageView) v.findViewById(R.id.pickerIcon);
                h.name = (TextView) v.findViewById(R.id.pickerName);
                h.check = (CheckBox) v.findViewById(R.id.pickerCheck);
                v.setTag(h);
            } else {
                h = (ViewHolder) v.getTag();
            }
            AppItem a = apps.get(p);
            h.icon.setImageDrawable(a.icon);
            h.name.setText(a.label);
            h.check.setChecked(selected.contains(a.pkg));
            return v;
        }
    }

    static class ViewHolder {
        ImageView icon;
        TextView name;
        CheckBox check;
    }
}
