package io.nyaink;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import java.net.URI;

public final class ConnectionActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ink.page(this, "连接 Mac");
        ScrollView scroll = new ScrollView(this);
        root.addView(scroll);
        LinearLayout panel = Ink.column(this);
        scroll.addView(panel);
        panel.addView(Ink.text(this, "在 Mac 上启动 NyaInk 服务，输入同一网络中的地址与配对码。HTTP 仅用于可信局域网。", 16, false));
        EditText address = new EditText(this);
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("http://192.168.1.23:8717");
        address.setText(Api.settings(this).getString("url", ""));
        panel.addView(address);
        EditText token = new EditText(this);
        token.setSingleLine();
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint("Mac 终端显示的配对码");
        token.setText(Api.settings(this).getString("token", ""));
        panel.addView(token);
        TextView status = Ink.text(this, "", 16, false);
        Button test = Ink.button(this, "保存并测试连接", v -> {
            String url = address.getText().toString().trim().replaceAll("/+$", "");
            String code = token.getText().toString().trim();
            try {
                URI uri = URI.create(url);
                if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                        || uri.getHost() == null || uri.getUserInfo() != null
                        || uri.getQuery() != null || uri.getFragment() != null || !uri.getPath().isEmpty()
                        || code.isEmpty()) throw new IllegalArgumentException();
            } catch (IllegalArgumentException e) {
                status.setText("请填写完整地址（含 http:// 或 https://）和配对码");
                return;
            }
            Api.settings(this).edit().putString("url", url).putString("token", code).apply();
            status.setText("正在验证…");
            v.setEnabled(false);
            new Thread(() -> {
                try {
                    Api.get(this, "/v1/tasks").getJSONArray("tasks");
                    runOnUiThread(() -> { v.setEnabled(true); status.setText("连接成功，返回即可使用"); });
                } catch (Exception e) {
                    runOnUiThread(() -> { v.setEnabled(true); status.setText("已保存，连接失败 · " + e.getMessage()); });
                }
            }).start();
        });
        panel.addView(test);
        status.setPadding(0, Ink.dp(this, 14), 0, Ink.dp(this, 14));
        panel.addView(status);
        panel.addView(Ink.button(this, "清除本机配对信息", v -> {
            Api.settings(this).edit().clear().apply();
            finish();
        }));
    }
}
