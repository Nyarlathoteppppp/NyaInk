package io.nyaink;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class Api {
    static SharedPreferences settings(Context c) {
        return c.getSharedPreferences("mac", Context.MODE_PRIVATE);
    }

    static boolean configured(Context c) {
        return !settings(c).getString("url", "").isEmpty();
    }

    static JSONObject get(Context c, String path) throws Exception {
        return request(c, path, null, null);
    }

    static JSONObject submit(Context c, String title) throws Exception {
        byte[] data = new JSONObject().put("title", title).toString().getBytes(StandardCharsets.UTF_8);
        return request(c, "/v1/tasks", "application/json", data);
    }

    static JSONObject uploadNote(Context c, byte[] png) throws Exception {
        return request(c, "/v1/notes", "image/png", png);
    }

    static void download(Context c, String path, File dest) throws IOException {
        try (OutputStream out = new FileOutputStream(dest)) {
            transfer(c, path, null, null, out);
        }
    }

    private static JSONObject request(Context c, String path, String type, byte[] data) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        transfer(c, path, type, data, output);
        return new JSONObject(output.toString("UTF-8"));
    }

    private static void transfer(Context c, String path, String type, byte[] data,
                                 OutputStream output) throws IOException {
        SharedPreferences prefs = settings(c);
        String url = prefs.getString("url", "");
        String token = prefs.getString("token", "");
        if (url.isEmpty() || token.isEmpty()) throw new IOException("请先连接 Mac");
        HttpURLConnection h = (HttpURLConnection) new URL(url + path).openConnection();
        try {
            h.setConnectTimeout(6000);
            h.setReadTimeout(20000);
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("Authorization", "Bearer " + token);
            if (data != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", type);
                h.setFixedLengthStreamingMode(data.length);
                try (OutputStream os = h.getOutputStream()) { os.write(data); }
            }
            int code = h.getResponseCode();
            if (code == 401) throw new IOException("配对码不匹配");
            if (code < 200 || code >= 300) throw new IOException("Mac 返回 HTTP " + code);
            try (InputStream in = h.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) output.write(buf, 0, n);
            }
        } finally {
            h.disconnect();
        }
    }
}
