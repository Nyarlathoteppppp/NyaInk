package io.nyaink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/** Only the system installer may install or remove an application. */
public final class AppsActivity extends Activity {
    private static final int PICK_APK = 1;
    private static final String APK_TYPE = "application/vnd.android.package-archive";
    private final ArrayList<ResolveInfo> apps = new ArrayList<>();
    private ArrayAdapter<ResolveInfo> adapter;
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            refreshApps();
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ink.page(this, "应用");
        LinearLayout actions = Ink.row(this);
        actions.addView(Ink.button(this, "安装 APK", v -> selectPackage()), Ink.share());
        LinearLayout.LayoutParams right = Ink.share();
        right.leftMargin = Ink.dp(this, 10);
        actions.addView(Ink.button(this, "默认桌面", v ->
                launch(new Intent(Settings.ACTION_HOME_SETTINGS), "本机未开放默认桌面设置")), right);
        root.addView(actions);
        if (Build.VERSION.SDK_INT < 29) {
            CheckBox boot = new CheckBox(this);
            boot.setText("开机打开 NyaInk，保留当前默认桌面");
            boot.setTextSize(16);
            boot.setTextColor(Ink.BLACK);
            boot.setButtonTintList(android.content.res.ColorStateList.valueOf(Ink.BLACK));
            boot.setMinHeight(Ink.dp(this, 54));
            boot.setChecked(BootReceiver.enabled(this));
            boot.setOnCheckedChangeListener((button, enabled) -> BootReceiver.setEnabled(this, enabled));
            root.addView(boot);
        }

        ListView list = new ListView(this);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = Ink.text(this, "系统没有列出其他可打开的应用", 16, false);
        empty.setPadding(0, Ink.dp(this, 20), 0, 0);
        root.addView(empty);
        list.setEmptyView(empty);
        adapter = new ArrayAdapter<ResolveInfo>(this, android.R.layout.simple_list_item_1, apps) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                LinearLayout row = (LinearLayout) recycled;
                if (row == null) {
                    row = Ink.row(AppsActivity.this);
                    TextView name = Ink.text(AppsActivity.this, "", 18, false);
                    name.setMinimumHeight(Ink.dp(AppsActivity.this, 62));
                    name.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    row.addView(name, Ink.share());
                    TextView menu = Ink.text(AppsActivity.this, "管理", 16, false);
                    menu.setGravity(android.view.Gravity.CENTER);
                    row.addView(menu, Ink.dp(AppsActivity.this, 76), -1);
                }
                ResolveInfo app = getItem(position);
                String title = titleOf(app);
                TextView name = (TextView) row.getChildAt(0);
                name.setText(title);
                Ink.clickable(name, v -> open(app.activityInfo));
                View menu = row.getChildAt(1);
                menu.setContentDescription("管理" + title);
                Ink.clickable(menu, v -> manage(app, title));
                return row;
            }
        };
        list.setAdapter(adapter);
    }

    private String titleOf(ResolveInfo app) {
        ActivityInfo info = app.activityInfo;
        if ("com.iflytek.ainote.launcher".equals(info.packageName)
                && "com.iflytek.ainote.ui.activity.MainLauncherActivity".equals(info.name))
            return "讯飞原厂桌面";
        if ("com.iflytek.ainote.settings".equals(info.packageName)
                && "com.iflytek.ainote.settings.ui.activity.MainActivity".equals(info.name))
            return "讯飞设置";
        return app.loadLabel(getPackageManager()).toString();
    }

    private void open(ActivityInfo info) {
        Intent intent = Intent.makeMainActivity(new ComponentName(info.packageName, info.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        launch(intent, "此应用已移除或系统不允许打开");
    }

    private void manage(ResolveInfo app, String title) {
        ActivityInfo info = app.activityInfo;
        Uri target = Uri.fromParts("package", info.packageName, null);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(title).setMessage(info.packageName)
                .setNegativeButton("取消", null)
                .setPositiveButton("应用信息", (d, which) ->
                        launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, target),
                                "本机未开放应用信息页"));
        if ((info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
            dialog.setNeutralButton("卸载", (d, which) ->
                    launch(new Intent(Intent.ACTION_DELETE, target), "系统不允许卸载此应用"));
        }
        dialog.show();
    }

    private void selectPackage() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(APK_TYPE);
        try {
            startActivityForResult(picker, PICK_APK);
        } catch (ActivityNotFoundException | SecurityException ex) {
            Toast.makeText(this, "系统未开放安装包选择器", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_APK || result != RESULT_OK || data == null || data.getData() == null) return;
        // Let the system handle per-source authorization and install confirmation.
        launch(new Intent(Intent.ACTION_VIEW).setDataAndType(data.getData(), APK_TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "系统没有可用的安装程序或未允许安装");
    }

    @Override protected void onResume() {
        super.onResume();
        // The Android 9 uninstaller can finish its UI before actually removing the package.
        IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addDataScheme("package");
        registerReceiver(packages, filter);
        refreshApps();
    }

    @Override protected void onPause() {
        unregisterReceiver(packages);
        super.onPause();
    }

    private void refreshApps() {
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
