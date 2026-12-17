package io.nyaink;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class MainActivity extends Activity {
    private TextView date;
    private TextView connect;
    private ImageView cover;
    private final Runnable dismiss = this::showDesktop;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null && showCover()) return;
        showDesktop();
    }

    private Bitmap artwork(String filename) {
        try (InputStream stream = getAssets().open(filename)) {
            return BitmapFactory.decodeStream(stream);
        } catch (IOException absent) {
            return null;
        }
    }

    private boolean showCover() {
        Bitmap image = artwork("startup.png");
        if (image == null) return false;
        cover = new ImageView(this);
        cover.setBackgroundColor(Ink.PAPER);
        cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cover.setImageBitmap(image);
        cover.setContentDescription("轻触进入 NyaInk");
        cover.setOnClickListener(v -> showDesktop());
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(cover);
        return true;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        // A launcher can start behind the lock screen. Count only visible time.
        if (cover != null) {
            cover.removeCallbacks(dismiss);
            if (focused) cover.postDelayed(dismiss, 2500);
        }
    }

    @Override protected void onDestroy() {
        if (cover != null) cover.removeCallbacks(dismiss);
        super.onDestroy();
    }

    private void showDesktop() {
        if (cover != null) {
            cover.removeCallbacks(dismiss);
            cover.setImageDrawable(null);
            cover = null;
        }
        LinearLayout root = Ink.base(this);
        int margin = Ink.dp(this, getResources().getConfiguration().screenWidthDp / 15);
        root.setPadding(margin, Ink.dp(this, 18), margin, Ink.dp(this, 34));
        LinearLayout top = Ink.row(this);
        TextView logo = Ink.text(this, "NyaInk", 28, true);
        logo.setTypeface(Typeface.SERIF, Typeface.BOLD);
        top.addView(logo, Ink.share());
        connect = Ink.action(this, "", 17, v -> open(ConnectionActivity.class));
        connect.setCompoundDrawablesWithIntrinsicBounds(R.drawable.laptop, 0, 0, 0);
        connect.setCompoundDrawablePadding(Ink.dp(this, 9));
        top.addView(connect);
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, -1, -1);
        LinearLayout page = Ink.column(this);
        scroll.addView(page);

        LinearLayout day = Ink.column(this);
        day.setGravity(Gravity.CENTER);
        Bitmap mascot = artwork("mascot.png");
        if (mascot != null) {
            ImageView illustration = new ImageView(this);
            illustration.setImageBitmap(mascot);
            illustration.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int height = Math.min(256, getResources().getConfiguration().screenHeightDp / 5);
            day.addView(illustration, -1, Ink.dp(this, height));
        }
        date = Ink.text(this, "", mascot == null ? 28 : 21, false);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, Ink.dp(this, mascot == null ? 0 : 26), 0, 0);
        day.addView(date);
        page.addView(day, new LinearLayout.LayoutParams(-1, -2, 1.25f));

        LinearLayout row = pair(page);
        entry(row, "任务", R.drawable.tasks, TasksActivity.class);
        entry(row, "书架", R.drawable.book, LibraryActivity.class);
        page.addView(divider(), -1, 1);
        row = pair(page);
        entry(row, "手写", R.drawable.pen, NotesActivity.class);
        entry(row, "应用", R.drawable.apps, AppsActivity.class);
        updateHeader();
    }

    private View divider() {
        View line = new View(this);
        line.setBackgroundColor(0xffb0b0b0);
        return line;
    }

    private LinearLayout pair(LinearLayout page) {
        LinearLayout row = Ink.row(this);
        page.addView(row, new LinearLayout.LayoutParams(-1, Ink.dp(this, 140), 1));
        return row;
    }

    private void entry(LinearLayout row, String label, int icon, Class<?> target) {
        if (row.getChildCount() != 0) row.addView(divider(), 1, -1);
        LinearLayout cell = Ink.column(this);
        cell.setGravity(Gravity.CENTER);
        Ink.clickable(cell, v -> open(target));
        TextView item = Ink.text(this, label, 23, false);
        item.setGravity(Gravity.CENTER);
        item.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
        item.setCompoundDrawablePadding(Ink.dp(this, 17));
        cell.addView(item, -2, -2);
        row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private void open(Class<?> activity) {
        startActivity(new Intent(this, activity));
    }

    @Override protected void onResume() {
        super.onResume();
        if (date != null) updateHeader();
    }

    private void updateHeader() {
        date.setText(new SimpleDateFormat("M 月 d 日   EEEE", Locale.CHINA).format(new Date()));
        connect.setText(Api.configured(this) ? "Mac 设置" : "连接 Mac");
    }
}
