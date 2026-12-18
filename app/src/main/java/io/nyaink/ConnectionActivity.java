package io.nyaink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.*;
import java.net.URI;

public final class ConnectionActivity extends Activity {
    private AlertDialog picker;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = Ink.page(this, "连接 Mac");
        ScrollView scroll = new ScrollView(this);
        root.addView(scroll);
        LinearLayout panel = Ink.column(this);
        scroll.addView(panel);
        SharedPreferences settings = Api.settings(this);
        panel.addView(Ink.text(this, "在 Mac 上启动 NyaInk 服务。两台设备连接同一可信网络后，可查找 Mac 或手动填写地址。", 16, false));
        LinearLayout row = Ink.row(this);
        row.setPadding(0, Ink.dp(this, 22), 0, 0);
        row.addView(Ink.text(this, "服务地址", 17, true), Ink.share());
        panel.addView(row);
        EditText address = new EditText(this);
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("http://192.168.1.23:8717");
        address.setText(settings.getString("url", ""));
        panel.addView(address);
        TextView codeLabel = Ink.text(this, "配对码", 17, true);
        codeLabel.setPadding(0, Ink.dp(this, 18), 0, 0);
        panel.addView(codeLabel);
        EditText token = new EditText(this);
        token.setSingleLine();
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint("Mac 终端显示的配对码");
        token.setText(settings.getString("token", ""));
        panel.addView(token);
        for (EditText field : new EditText[]{address, token}) {
            field.setTextColor(Ink.BLACK);
            field.setHintTextColor(0xff686868);
            field.setBackgroundTintList(ColorStateList.valueOf(Ink.BLACK));
        }
        panel.addView(Ink.text(this, "核对地址后再连接。HTTP 会以明文传输配对码。", 14, false));
        panel.addView(new android.view.View(this), -1, Ink.dp(this, 22));
        TextView status = Ink.text(this, "", 16, false);
        address.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                status.setText("");
                // Never carry a saved credential across endpoints, including manual edits.
                if (!settings.getString("url", "").equals(value.toString().trim().replaceAll("/+$", ""))
                        && settings.getString("token", "").contentEquals(token.getText())) {
                    token.setText("");
                }
            }
        });
        Button find = Ink.button(this, "查找 Mac", v ->
                picker = MacPicker.show(this, url -> address.setText(url)));
        row.addView(find);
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
            settings.edit().putString("url", url).putString("token", code).apply();
            status.setText("正在验证…");
            v.setEnabled(false);
            find.setEnabled(false);
            address.setEnabled(false);
            token.setEnabled(false);
            new Thread(() -> {
                String message;
                try {
                    Api.get(this, "/v1/tasks").getJSONArray("tasks");
                    message = "连接成功，返回即可使用";
                } catch (Exception e) {
                    message = "已保存，连接失败 · " + e.getMessage();
                }
                String result = message;
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    v.setEnabled(true);
                    find.setEnabled(true);
                    address.setEnabled(true);
                    token.setEnabled(true);
                    status.setText(result);
                });
            }).start();
        });
        panel.addView(test);
        status.setPadding(0, Ink.dp(this, 14), 0, Ink.dp(this, 14));
        panel.addView(status);
        panel.addView(Ink.button(this, "清除本机配对信息", v -> {
            settings.edit().clear().apply();
            finish();
        }));
    }

    @Override protected void onPause() {
        if (picker != null) {
            picker.dismiss();
            picker = null;
        }
        super.onPause();
    }
}
