package io.nyaink;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

public final class MainActivity extends Activity {
    private TextView date;
    private Button connect;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ink.base(this);
        LinearLayout top = Ink.row(this);
        TextView logo = Ink.text(this, "NyaInk", 27, true);
        logo.setTypeface(Typeface.SERIF, Typeface.BOLD);
        top.addView(logo, Ink.share());
        connect = Ink.button(this, "连接 Mac", v -> open(ConnectionActivity.class));
        top.addView(connect);
        root.addView(top);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, -1, -1);
        LinearLayout page = Ink.column(this);
        scroll.addView(page);
        FrameLayout landscape = new FrameLayout(this);
        landscape.setMinimumHeight(Ink.dp(this, 140));
        landscape.addView(new Ridge(this));
        date = Ink.text(this, "", 20, true);
        date.setPadding(0, Ink.dp(this, 18), 0, 0);
        landscape.addView(date);
        page.addView(landscape, new LinearLayout.LayoutParams(-1, -2, 2));
        Ink.rule(page, 2);
        entry(page, "01", "任务", "发给 Mac · 查看进度和结果", TasksActivity.class);
        entry(page, "02", "书架", "PDF、纯文本与 Markdown", LibraryActivity.class);
        entry(page, "03", "手写", "本地便签 · 按页发送", NotesActivity.class);
        entry(page, "04", "应用", "打开其他应用 · 桌面设置", AppsActivity.class);
    }

    private void entry(LinearLayout page, String n, String title, String subtitle, Class<?> target) {
        LinearLayout row = Ink.row(this);
        row.setMinimumHeight(Ink.dp(this, 80));
        row.setFocusable(true);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setOnClickListener(v -> open(target));
        TextView number = Ink.text(this, n, 15, false);
        number.setTypeface(Typeface.MONOSPACE);
        row.addView(number, Ink.dp(this, 44), -2);
        LinearLayout label = Ink.column(this);
        label.addView(Ink.text(this, title, 23, true));
        label.addView(Ink.text(this, subtitle, 14, false));
        row.addView(label, Ink.share());
        row.addView(Ink.text(this, "›", 30, false));
        page.addView(row, new LinearLayout.LayoutParams(-1, -2, 1));
        Ink.rule(page, 1);
    }

    private void open(Class<?> activity) {
        startActivity(new Intent(this, activity));
    }

    @Override protected void onResume() {
        super.onResume();
        date.setText(new SimpleDateFormat("M 月 d 日   EEEE", Locale.CHINA).format(new Date()));
        connect.setText(Api.configured(this) ? "Mac 设置" : "连接 Mac");
    }

    /** Static ink landscape. Recomputed only when the available area changes. */
    private static final class Ridge extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path[] ridges = {new Path(), new Path(), new Path(), new Path()};
        final int[] tones = {0xffd4d4d4, 0xffaaaaaa, 0xff777777, 0xff262626};

        Ridge(Context c) { super(c); }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            Random random = new Random(971);
            for (int i = 0; i < ridges.length; i++) {
                Path path = ridges[i];
                path.reset();
                path.moveTo(0, h);
                float grain = 0;
                for (int x = 0; x <= w; x++) {
                    double t = (double) x / w;
                    grain = grain * .94f + random.nextFloat() - .5f;
                    double height = .34 + i * .144 + Math.max(0, .72 - t) * (.87 - i * .21)
                            + .086 * Math.sin(14 * t + i * 2) + .034 * Math.cos(39 * t + i)
                            + .009 * Math.sin(146 * t) + grain * .008;
                    path.lineTo(x, (float)(h * height));
                }
                path.lineTo(w, h);
                path.close();
            }
        }

        @Override protected void onDraw(Canvas c) {
            paint.setColor(Ink.BLACK);
            c.drawCircle(getWidth() * .74f, getHeight() * .25f,
                    Math.min(getWidth() * .07f, getHeight() * .14f), paint);
            for (int i = 0; i < ridges.length; i++) {
                paint.setColor(tones[i]);
                c.drawPath(ridges[i], paint);
            }
        }
    }
}
