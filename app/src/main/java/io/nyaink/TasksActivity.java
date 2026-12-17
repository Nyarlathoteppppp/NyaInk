package io.nyaink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

public final class TasksActivity extends Activity {
    private final Tasks tasks = new Tasks();
    private TextView status;
    private Button compose, refresh, connect;
    private String draft = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) draft = state.getString("draft", "");
        LinearLayout root = Ink.page(this, "任务");
        LinearLayout tools = Ink.row(this);
        compose = Ink.button(this, "新任务", v -> composeTask());
        refresh = Ink.button(this, "刷新", v -> sync(null));
        connect = Ink.button(this, "连接 Mac", v ->
                startActivity(new Intent(this, ConnectionActivity.class)));
        tools.addView(compose, Ink.share());
        LinearLayout.LayoutParams middle = Ink.share();
        middle.leftMargin = middle.rightMargin = Ink.dp(this, 8);
        tools.addView(refresh, middle);
        tools.addView(connect, Ink.share());
        root.addView(tools);
        status = Ink.text(this, "", 15, false);
        int gap = Ink.dp(this, 14);
        status.setPadding(0, gap, 0, gap);
        root.addView(status);
        ListView list = new ListView(this);
        list.setAdapter(tasks);
        list.setOnItemClickListener((parent, v, position, id) -> detail(tasks.getItem(position)));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    @Override protected void onResume() {
        super.onResume();
        if (!connect.isEnabled()) return;
        tasks.replace(new JSONArray());
        if (Api.configured(this)) {
            connect.setText("Mac 设置");
            sync(null);
        } else {
            connect.setText("连接 Mac");
            setBusy(false);
            status.setText("请先点「连接 Mac」填写服务地址和配对码。");
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("draft", draft);
        super.onSaveInstanceState(state);
    }

    private void composeTask() {
        EditText input = new EditText(this);
        input.setHint("要交给 Mac 的任务");
        input.setMinLines(2);
        input.setText(draft);
        input.setSelection(draft.length());
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("新任务")
                .setMessage("发送后进入队列，在 Mac 上确认并执行。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("发送", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = input.getText().toString().trim();
            if (title.isEmpty()) {
                input.setError("请填写任务内容");
                return;
            }
            dialog.dismiss();
            draft = title;
            sync(title);
        });
    }

    private void setBusy(boolean busy) {
        boolean enabled = !busy && Api.configured(this);
        compose.setEnabled(enabled);
        refresh.setEnabled(enabled);
        connect.setEnabled(!busy);
    }

    // A failed refresh after a successful POST must not prompt a duplicate submission.
    private void sync(String title) {
        setBusy(true);
        status.setText(title == null ? "正在读取任务…" : "正在发送…");
        new Thread(() -> {
            String receipt = "";
            JSONArray result = null;
            String message;
            try {
                if (title != null) {
                    receipt = "已提交 #" + Api.submit(this, title).getString("id") + "   ";
                }
                result = Api.get(this, "/v1/tasks").getJSONArray("tasks");
                message = receipt + (result.length() == 0 ? "队列为空，点「新任务」开始。"
                        : "共 " + result.length() + " 条   ·   点按查看结果");
            } catch (Exception e) {
                message = receipt + (title != null && receipt.isEmpty()
                        ? "提交未确认，请先刷新核对队列。" : "刷新失败 · ") + e.getMessage();
            }
            JSONArray rows = result;
            boolean sent = !receipt.isEmpty();
            String caption = message;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (sent) draft = "";
                if (rows != null) tasks.replace(rows);
                status.setText(caption);
                setBusy(false);
            });
        }).start();
    }

    private static String label(JSONObject task) {
        String state = task.optString("status");
        switch (state) {
            case "queued": state = "待处理"; break;
            case "running": state = "进行中"; break;
            case "done": state = "已完成"; break;
            case "failed": state = "失败"; break;
        }
        return "#" + task.optString("id") + "   ·   " + state;
    }

    private void detail(JSONObject task) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = Ink.column(this);
        int pad = Ink.dp(this, 20);
        panel.setPadding(pad, pad, pad, pad);
        TextView title = Ink.text(this, task.optString("title"), 19, true);
        title.setTextIsSelectable(true);
        panel.addView(title);
        String body = task.optString("result");
        TextView answer = Ink.text(this, body.isEmpty() ? "暂无返回内容" : body, 17, false);
        answer.setPadding(0, pad, 0, 0);
        answer.setTextIsSelectable(true);
        panel.addView(answer);
        scroll.addView(panel);
        new AlertDialog.Builder(this).setTitle(label(task)).setView(scroll)
                .setPositiveButton("关闭", null).show();
    }

    private final class Tasks extends BaseAdapter {
        private JSONArray rows = new JSONArray();

        void replace(JSONArray items) {
            rows = items;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return rows.length(); }
        @Override public JSONObject getItem(int position) { return rows.optJSONObject(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout row = (LinearLayout) recycled;
            if (row == null) {
                row = Ink.column(TasksActivity.this);
                int gap = Ink.dp(TasksActivity.this, 14);
                row.setPadding(0, gap, 0, gap);
                row.addView(Ink.text(TasksActivity.this, "", 14, false));
                TextView title = Ink.text(TasksActivity.this, "", 19, true);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(title);
            }
            JSONObject task = getItem(position);
            ((TextView) row.getChildAt(0)).setText(label(task));
            ((TextView) row.getChildAt(1)).setText(task.optString("title"));
            return row;
        }
    }
}
