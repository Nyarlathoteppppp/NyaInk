package io.nyaink;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.function.Consumer;

/** Browse on demand. Only resolve the chosen service, without using the pairing code. */
final class MacPicker implements NsdManager.DiscoveryListener {
    private final Activity activity;
    private final NsdManager nsd;
    private final Consumer<String> select;
    private final AlertDialog dialog;
    private final TextView status;
    private final LinearLayout devices;
    private boolean browsing, resolving;

    static AlertDialog show(Activity activity, Consumer<String> select) {
        MacPicker picker = new MacPicker(activity, select);
        picker.dialog.show();
        picker.start();
        return picker.dialog;
    }

    private MacPicker(Activity activity, Consumer<String> select) {
        this.activity = activity;
        this.select = select;
        nsd = activity.getSystemService(NsdManager.class);
        LinearLayout content = Ink.column(activity);
        int pad = Ink.dp(activity, 22);
        content.setPadding(pad, pad, pad, pad);
        content.addView(Ink.text(activity, "查找 Mac", 21, true));
        status = Ink.text(activity, "正在查找… 请确认 Mac 已开启局域网服务。", 16, false);
        status.setPadding(0, pad, 0, pad);
        content.addView(status);
        ScrollView scroll = new ScrollView(activity);
        devices = Ink.column(activity);
        scroll.addView(devices);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        dialog = new AlertDialog.Builder(activity).setView(content).create();
        content.addView(Ink.action(activity, "返回手动输入", 16, v -> dialog.dismiss()));
        dialog.setOnDismissListener(d -> stop());
    }

    private void start() {
        if (nsd != null) {
            try {
                nsd.discoverServices("_nyaink._tcp.", NsdManager.PROTOCOL_DNS_SD, this);
                browsing = true;
                return;
            } catch (SecurityException | IllegalStateException ignored) {}
        }
        status.setText("系统未开放局域网查找，请手动输入地址。");
    }

    private void stop() {
        // The service can remove a listener while its last callback is queued on the UI thread.
        if (browsing) {
            try { nsd.stopServiceDiscovery(this); } catch (IllegalArgumentException alreadyStopped) {}
        }
        if (resolving && Build.VERSION.SDK_INT >= 34) {
            try { nsd.stopServiceResolution(resolver); } catch (IllegalArgumentException alreadyResolved) {}
        }
    }

    private void update(Runnable action) {
        activity.runOnUiThread(() -> {
            if (dialog.isShowing()) action.run();
        });
    }

    @Override public void onDiscoveryStarted(String type) {}
    @Override public void onDiscoveryStopped(String type) {}
    @Override public void onStopDiscoveryFailed(String type, int error) {}

    @Override public void onStartDiscoveryFailed(String type, int error) {
        update(() -> {
            browsing = false;
            status.setText("查找失败，请检查 Wi-Fi 或手动输入地址。");
        });
    }

    @Override public void onServiceFound(NsdServiceInfo info) {
        update(() -> {
            String name = info.getServiceName();
            if (devices.findViewWithTag(name) != null) return;
            TextView item = Ink.button(activity, name, v -> resolve(info));
            item.setTag(name);
            devices.addView(item);
            if (!resolving) status.setText("选择一台 Mac，填入服务地址。");
        });
    }

    @Override public void onServiceLost(NsdServiceInfo info) {
        update(() -> {
            devices.removeView(devices.findViewWithTag(info.getServiceName()));
            if (!resolving && devices.getChildCount() == 0) status.setText("正在查找同一网络上的 Mac…");
        });
    }

    private void resolve(NsdServiceInfo info) {
        if (resolving) return;
        resolving = true;
        status.setText("正在获取服务地址…");
        nsd.resolveService(info, resolver);
    }

    // Android 9 tracks active listeners by identity across both discovery and resolution.
    private final NsdManager.ResolveListener resolver = new NsdManager.ResolveListener() {
        @Override public void onResolveFailed(NsdServiceInfo info, int error) {
            update(() -> {
                resolving = false;
                status.setText("无法获取地址，请重新选择或手动输入。");
            });
        }

        @Override public void onServiceResolved(NsdServiceInfo info) {
            update(() -> {
                resolving = false;
                InetAddress host = info.getHost();
                String ip = host.getHostAddress();
                if (host instanceof Inet6Address) ip = "[" + ip + "]";
                select.accept("http://" + ip + ":" + info.getPort());
                dialog.dismiss();
            });
        }
    };
}
