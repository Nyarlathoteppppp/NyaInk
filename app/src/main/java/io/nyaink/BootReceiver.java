package io.nyaink;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Optional on Android 8–9 when the owner wants to retain the stock HOME app. */
public final class BootReceiver extends BroadcastReceiver {
    // Android 9 can lose a component-state change if rebooted immediately after the tap.
    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("startup", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return settings(context).getBoolean("open", false);
    }

    static void setEnabled(Context context, boolean enabled) {
        settings(context).edit().putBoolean("open", enabled).apply();
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT < 29 && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && enabled(context)) {
            context.startActivity(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
