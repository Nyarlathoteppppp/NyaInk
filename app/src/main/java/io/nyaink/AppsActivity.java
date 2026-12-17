package io.nyaink;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/** Show only launchable activities exposed by the installed system. */
public final class AppsActivity extends Activity {
    private final ArrayList<ResolveInfo> apps = new ArrayList<>();
    private ArrayAdapter<ResolveInfo> adapter;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ink.page(this, "应用");
        root.addView(Ink.button(this, "在系统设置中选择默认桌面", v ->
                launch(new Intent(Settings.ACTION_HOME_SETTINGS), "本机未开放默认桌面设置")));

        ListView list = new ListView(this);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = Ink.text(this, "系统没有列出其他可打开的应用", 16, false);
        empty.setPadding(0, Ink.dp(this, 20), 0, 0);
        root.addView(empty);
        list.setEmptyView(empty);
        adapter = new ArrayAdapter<ResolveInfo>(this, android.R.layout.simple_list_item_1, apps) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView label = recycled == null ? Ink.text(AppsActivity.this, "", 18, false)
                        : (TextView) recycled;
                int pad = Ink.dp(AppsActivity.this, 16);
                label.setPadding(0, pad, 0, pad);
                label.setText(getItem(position).loadLabel(getPackageManager()));
                return label;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, index, id) -> {
            ActivityInfo info = apps.get(index).activityInfo;
            ComponentName component = new ComponentName(info.packageName, info.name);
            Intent intent = Intent.makeMainActivity(component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            launch(intent, "此应用已移除或系统不允许打开");
        });
    }

    @Override protected void onResume() {
        super.onResume();
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        apps.clear();
        for (ResolveInfo entry : pm.queryIntentActivities(main, 0)) {
            ActivityInfo info = entry.activityInfo;
            if (info.exported && !getPackageName().equals(info.packageName)) apps.add(entry);
        }
        apps.sort(new ResolveInfo.DisplayNameComparator(pm));
        adapter.notifyDataSetChanged();
    }

    private void launch(Intent intent, String unavailable) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException ex) {
            Toast.makeText(this, unavailable, Toast.LENGTH_LONG).show();
        }
    }
}
