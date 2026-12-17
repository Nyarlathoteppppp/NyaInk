package io.nyaink;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ink {
    static final int BLACK = 0xff151515, PAPER = 0xffffffff;

    static int dp(Context c, int value) {
        return Math.round(c.getResources().getDisplayMetrics().density * value);
    }

    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    static LinearLayout column(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    static TextView text(Context c, String value, int sp, boolean bold) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(BLACK);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setIncludeFontPadding(false);
        return t;
    }

    private static GradientDrawable box(Context c, int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(c, 1), BLACK);
        d.setCornerRadius(dp(c, 4));
        return d;
    }

    static Button button(Context c, String label, View.OnClickListener click) {
        Button b = new Button(c);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(BLACK);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(c, 46));
        b.setMinimumHeight(dp(c, 46));
        b.setStateListAnimator(null);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, box(c, 0xffcccccc));
        bg.addState(new int[]{-android.R.attr.state_enabled}, box(c, 0xffe5e5e5));
        bg.addState(new int[]{}, box(c, PAPER));
        b.setBackground(bg);
        b.setPadding(dp(c, 8), dp(c, 5), dp(c, 8), dp(c, 5));
        b.setOnClickListener(click);
        return b;
    }

    static void rule(LinearLayout root, int thickness) {
        View line = new View(root.getContext());
        line.setBackgroundColor(BLACK);
        root.addView(line, -1, dp(root.getContext(), thickness));
    }

    static LinearLayout.LayoutParams share() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    static LinearLayout base(Activity a) {
        a.getWindow().setStatusBarColor(PAPER);
        a.getWindow().setNavigationBarColor(PAPER);
        a.getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout root = column(a);
        root.setBackgroundColor(PAPER);
        root.setPadding(dp(a, 16), dp(a, 10), dp(a, 16), dp(a, 12));
        a.setContentView(root);
        return root;
    }

    static LinearLayout page(Activity a, String title) {
        LinearLayout root = base(a);
        LinearLayout header = row(a);
        header.addView(button(a, "‹  返回", v -> a.finish()));
        TextView heading = text(a, title, 23, true);
        heading.setPadding(dp(a, 14), 0, 0, 0);
        header.addView(heading, share());
        root.addView(header);
        root.addView(new View(a), -1, dp(a, 12));
        return root;
    }
}
