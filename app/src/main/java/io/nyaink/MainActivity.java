package io.nyaink;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class MainActivity extends Activity {
    private TextView clock, greeting, year, month, battery, connect, title, progress;
    private TextView tasks, books, notes, apps;
    private String owner, today;
    private int gap, radius;
    private final ExecutorService inventory = Executors.newSingleThreadExecutor();
    private final TextView[] days = new TextView[7];
    private LinearLayout reading;
    private ImageView cover;
    private int width;
    private final Runnable dismiss = this::showDesktop;

    // The system already supplies minute ticks and battery changes. No background timer.
    private final BroadcastReceiver indicators = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) showBattery(Math.round(100f * level / scale));
            } else {
                updateTime();
            }
        }
    };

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
        inventory.shutdown();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (clock != null) resumeDesktop();
    }

    @Override protected void onPause() {
        if (clock != null) unregisterReceiver(indicators);
        if (cover != null) cover.removeCallbacks(dismiss);
        super.onPause();
    }

    private void resumeDesktop() {
        updateTime();
        updateReading();
        boolean configured = Api.configured(this);
        connect.setText(configured ? "Mac 设置" : "连接 Mac");
        tasks.setText(configured ? "已配置 Mac" : "未配置 Mac");
        SharedPreferences notebook = getSharedPreferences("notebook", MODE_PRIVATE);
        notes.setText("第 " + notebook.getInt("page", 1) + " 页");
        inventory.execute(this::countItems);
        IntentFilter filter = new IntentFilter(Intent.ACTION_TIME_TICK);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        registerReceiver(indicators, filter);
    }

    private int dp(int size) {
        return Ink.dp(this, size);
    }

    // Scale for the 825 dp portrait screen while keeping labels legible on smaller devices.
    private int size(int normal, int minimum) {
        return Math.max(minimum, normal * width / 825);
    }

    private void showDesktop() {
        boolean fromCover = cover != null;
        if (fromCover) {
            cover.removeCallbacks(dismiss);
            cover.setImageDrawable(null);
            cover = null;
        }
        LinearLayout root = Ink.base(this);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        width = Math.min(825, getResources().getConfiguration().screenWidthDp);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(0, 0, 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(scroll, dp(width), MATCH_PARENT);
        LinearLayout page = Ink.column(this);
        gap = dp(size(18, 12));
        radius = dp(size(24, 16));
        int margin = dp(size(40, 16));
        page.setPadding(margin, dp(size(32, 14)), margin, dp(size(34, 16)));
        scroll.addView(page);

        owner = readOwner();
        header(page);
        dayPanel(page);
        week(page);
        recent(page);
        LinearLayout first = tileRow(page);
        tasks = tile(first, "任务", R.drawable.home_task, TasksActivity.class, R.drawable.home_orbit);
        books = tile(first, "书架", R.drawable.book, LibraryActivity.class, 0);
        LinearLayout second = tileRow(page);
        notes = tile(second, "手写", R.drawable.pen, NotesActivity.class, R.drawable.home_lines);
        apps = tile(second, "应用", R.drawable.apps, AppsActivity.class, 0);
        if (fromCover) resumeDesktop();
    }

    private String readOwner() {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                getAssets().open("owner.txt"), StandardCharsets.UTF_8))) {
            String name = input.readLine();
            return name == null ? "" : name.trim();
        } catch (IOException absent) {
            return "";
        }
    }

    private GradientDrawable panel(int fill, int corners, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(corners);
        if (stroke != 0) shape.setStroke(dp(size(2, 1)), stroke);
        return shape;
    }

    private void surface(View view, int fill, int corners, int stroke, View.OnClickListener action) {
        StateListDrawable shades = new StateListDrawable();
        int down = fill == Ink.BLACK ? 0xff444444 : 0xffd9d9d9;
        shades.addState(new int[]{android.R.attr.state_pressed}, panel(down, corners, stroke));
        shades.addState(new int[]{android.R.attr.state_focused}, panel(fill, corners, Ink.BLACK));
        shades.addState(new int[]{}, panel(fill, corners, stroke));
        view.setBackground(shades);
        view.setFocusable(true);
        view.setOnClickListener(action);
    }

    private ImageView symbol(int resource, int tint) {
        ImageView image = new ImageView(this);
        image.setImageResource(resource);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (tint != 0) image.setColorFilter(tint);
        return image;
    }

    private void header(LinearLayout page) {
        LinearLayout bar = Ink.row(this);
        TextView logo = Ink.text(this, "NyaInk", size(36, 21), true);
        logo.setTypeface(Typeface.SERIF, Typeface.BOLD);
        logo.setLetterSpacing(-0.035f);
        bar.addView(logo, Ink.share());
        connect = Ink.text(this, "", size(20, 14), false);
        connect.setGravity(Gravity.CENTER);
        connect.setCompoundDrawablesWithIntrinsicBounds(R.drawable.laptop, 0, 0, 0);
        connect.setCompoundDrawablePadding(dp(size(9, 4)));
        int padding = dp(size(21, 8));
        connect.setPadding(padding, 0, padding, 0);
        surface(connect, 0xffe6e6e6, radius, 0, v -> open(ConnectionActivity.class));
        bar.addView(connect, WRAP_CONTENT, dp(size(53, 44)));
        battery = Ink.text(this, "", size(20, 14), false);
        battery.setGravity(Gravity.CENTER_VERTICAL);
        battery.setPadding(dp(size(26, 10)), 0, 0, 0);
        battery.setCompoundDrawablePadding(dp(size(9, 5)));
        battery.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.home_battery, 0);
        bar.addView(battery);
        page.addView(bar);
    }

    private void showBattery(int percent) {
        String label = percent + "%";
        if (label.contentEquals(battery.getText())) return;
        battery.setText(label);
        battery.setContentDescription("电量 " + label);
        battery.getCompoundDrawables()[2].setLevel(percent * 100);
    }

    private TextView line(int minimum, int maximum, int gravity) {
        TextView text = Ink.text(this, "", maximum, false);
        text.setSingleLine();
        text.setHorizontallyScrolling(false);
        text.setGravity(gravity);
        text.setAutoSizeTextTypeUniformWithConfiguration(minimum, maximum, 1, TypedValue.COMPLEX_UNIT_DIP);
        return text;
    }

    private void dayPanel(LinearLayout page) {
        LinearLayout row = Ink.row(this);
        page.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, dp(size(284, 132)), 2));
        LinearLayout heading = Ink.column(this);
        Bitmap mascot = artwork("mascot.png");
        row.addView(heading, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 58));
        int align = mascot == null ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL;
        greeting = line(12, size(26, 16), align);
        greeting.setTextColor(0xff444444);
        greeting.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.addView(greeting, MATCH_PARENT, dp(size(56, 26)));
        clock = line(28, size(140, 54), align);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        clock.setLetterSpacing(-0.045f);
        heading.addView(clock, MATCH_PARENT, dp(size(165, 68)));
        if (mascot != null) {
            ImageView illustration = new ImageView(this);
            illustration.setImageBitmap(mascot);
            illustration.setScaleType(ImageView.ScaleType.FIT_CENTER);
            row.addView(illustration, new LinearLayout.LayoutParams(0, dp(size(260, 110)), 42));
        }
    }

    private void week(LinearLayout page) {
        LinearLayout strip = Ink.row(this);
        strip.setBackground(panel(0xffe6e6e6, radius, 0));
        int inset = dp(size(18, 5));
        strip.setPadding(inset, 0, inset, 0);
        page.addView(strip, MATCH_PARENT, dp(size(136, 84)));
        LinearLayout stamp = Ink.column(this);
        stamp.setGravity(Gravity.CENTER);
        year = Ink.text(this, "", size(19, 12), false);
        year.setTextColor(0xff4a4a4a);
        month = Ink.text(this, "", size(30, 15), true);
        month.setPadding(0, dp(size(6, 3)), 0, 0);
        stamp.addView(year, WRAP_CONTENT, WRAP_CONTENT);
        stamp.addView(month, WRAP_CONTENT, WRAP_CONTENT);
        strip.addView(stamp, dp(size(104, 48)), WRAP_CONTENT);
        View divider = new View(this);
        divider.setBackgroundColor(0xff888888);
        LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(dp(size(2, 1)), dp(size(64, 44)));
        rule.leftMargin = rule.rightMargin = dp(size(15, 4));
        strip.addView(divider, rule);
        for (int i = 0; i < days.length; i++) {
            TextView day = days[i] = Ink.text(this, "", size(26, 14), false);
            day.setGravity(Gravity.CENTER);
            day.setLineSpacing(dp(size(10, 4)), 1f);
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(size(100, 60)), 1);
            cell.leftMargin = cell.rightMargin = dp(size(10, 2));
            strip.addView(day, cell);
        }
    }

    private void updateTime() {
        Calendar now = Calendar.getInstance();
        Date instant = now.getTime();
        String time = new SimpleDateFormat("HH:mm", Locale.CHINA).format(instant);
        if (!time.contentEquals(clock.getText())) clock.setText(time);
        int hour = now.get(Calendar.HOUR_OF_DAY);
        String hello = hour < 5 || hour >= 18 ? "晚上好" : hour < 11 ? "早上好" : hour < 14 ? "中午好" : "下午好";
        if (!owner.isEmpty()) hello += "，" + owner;
        if (!hello.contentEquals(greeting.getText())) greeting.setText(hello);
        String date = new SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(instant);
        if (date.equals(today)) return;
        today = date;
        year.setText(String.valueOf(now.get(Calendar.YEAR)));
        month.setText((now.get(Calendar.MONTH) + 1) + " 月");
        int index = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        now.add(Calendar.DAY_OF_MONTH, -index);
        for (int i = 0; i < days.length; i++) {
            TextView day = days[i];
            String weekday = "一二三四五六日".substring(i, i + 1);
            SpannableString label = new SpannableString(
                    weekday + "\n" + now.get(Calendar.DAY_OF_MONTH));
            label.setSpan(new RelativeSizeSpan(0.77f), 0, 1, 0);
            day.setText(label);
            day.setTypeface(Typeface.DEFAULT, i == index ? Typeface.BOLD : Typeface.NORMAL);
            day.setTextColor(i == index ? Ink.PAPER : Ink.BLACK);
            day.setBackground(i == index ? panel(Ink.BLACK, dp(40), 0) : null);
            day.setContentDescription((i == index ? "今天，" : "") + (now.get(Calendar.MONTH) + 1)
                    + "月" + now.get(Calendar.DAY_OF_MONTH) + "日，星期" + weekday);
            now.add(Calendar.DAY_OF_MONTH, 1);
        }
    }

    private void recent(LinearLayout page) {
        reading = Ink.row(this);
        int inset = dp(size(27, 10));
        reading.setPadding(inset, 0, inset, 0);
        TextView badge = Ink.text(this, "续读", size(17, 13), true);
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(Ink.PAPER);
        badge.setBackground(panel(Ink.BLACK, dp(size(11, 7)), 0));
        reading.addView(badge, dp(size(66, 44)), dp(size(38, 28)));
        title = Ink.text(this, "", size(25, 16), true);
        title.setPadding(dp(size(24, 9)), 0, dp(size(20, 7)), 0);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        reading.addView(title, Ink.share());
        progress = Ink.text(this, "", size(19, 14), false);
        progress.setPadding(0, 0, dp(size(12, 5)), 0);
        reading.addView(progress);
        ImageView arrow = symbol(R.drawable.back, Ink.BLACK);
        arrow.setScaleX(-1);
        reading.addView(arrow);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, dp(size(92, 52)));
        params.topMargin = gap;
        page.addView(reading, params);
    }

    private void updateReading() {
        SharedPreferences prefs = getSharedPreferences(LibraryActivity.PROGRESS, MODE_PRIVATE);
        String name = prefs.getString(LibraryActivity.LAST_BOOK, null);
        if (name == null || !new File(getDir("books", MODE_PRIVATE), name).isFile()) {
            reading.setVisibility(View.GONE);
            return;
        }
        reading.setVisibility(View.VISIBLE);
        title.setText(name.substring(0, name.lastIndexOf('.')));
        progress.setText(prefs.getString(name + "/label", ""));
        surface(reading, Ink.PAPER, radius, 0xff616161, v -> startActivities(new Intent[]{
                new Intent(this, LibraryActivity.class),
                new Intent(this, ReaderActivity.class).putExtra(LibraryActivity.BOOK, name)
        }));
    }

    private LinearLayout tileRow(LinearLayout page) {
        LinearLayout row = Ink.row(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, dp(size(195, 126)), 1);
        params.topMargin = gap;
        page.addView(row, params);
        return row;
    }

    private TextView tile(LinearLayout row, String label, int icon, Class<?> target, int decoration) {
        boolean primary = target == TasksActivity.class;
        boolean shaded = target == AppsActivity.class;
        int foreground = primary ? Ink.PAPER : Ink.BLACK;
        int fill = primary ? Ink.BLACK : shaded ? 0xffe6e6e6 : Ink.PAPER;
        FrameLayout tile = new FrameLayout(this);
        surface(tile, fill, radius, fill == Ink.PAPER ? 0xff616161 : 0, v -> open(target));
        tile.setClipToOutline(true);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
        if (row.getChildCount() > 0) half.leftMargin = gap;
        row.addView(tile, half);
        if (decoration != 0) {
            int side = dp(primary ? size(146, 64) : size(116, 45));
            FrameLayout.LayoutParams art = new FrameLayout.LayoutParams(side, side,
                    Gravity.END | Gravity.BOTTOM);
            art.bottomMargin = dp(primary ? size(6, 4) : size(20, 12));
            tile.addView(symbol(decoration, 0), art);
        }

        LinearLayout content = Ink.column(this);
        int inset = dp(size(26, 14));
        content.setPadding(inset, inset, inset, inset);
        tile.addView(content, MATCH_PARENT, MATCH_PARENT);
        int side = dp(size(59, 39));
        ImageView mark = symbol(icon, primary ? Ink.BLACK : Ink.PAPER);
        int padding = dp(size(12, 8));
        mark.setPadding(padding, padding, padding, padding);
        mark.setBackground(panel(foreground, dp(size(16, 11)), 0));
        content.addView(mark, side, side);
        content.addView(new View(this), new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        TextView name = Ink.text(this, label, size(32, 20), true);
        name.setTextColor(foreground);
        content.addView(name);
        TextView detail = Ink.text(this, "", size(19, 13), false);
        detail.setTextColor(primary ? 0xffdddddd : 0xff444444);
        detail.setPadding(0, dp(size(7, 3)), 0, 0);
        content.addView(detail);
        return detail;
    }

    private void countItems() {
        File[] files = getDir("books", MODE_PRIVATE).listFiles(file ->
                file.isFile() && LibraryActivity.supported(LibraryActivity.format(file.getName())));
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        HashSet<String> packages = new HashSet<>();
        for (ResolveInfo entry : getPackageManager().queryIntentActivities(launch, 0)) {
            String name = entry.activityInfo.packageName;
            if (entry.activityInfo.exported && !name.equals(getPackageName())) packages.add(name);
        }
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            books.setText(files == null ? "本机书架" : "本机 " + files.length + " 本");
            apps.setText("共 " + packages.size() + " 个应用");
        });
    }

    private void open(Class<?> activity) {
        startActivity(new Intent(this, activity));
    }
}
