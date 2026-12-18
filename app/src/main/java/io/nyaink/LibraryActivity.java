package io.nyaink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LibraryActivity extends Activity {
    private static final int PICK_BOOK = 10;
    static final String PROGRESS = "reading-position";
    static final String LAST_BOOK = "/last-book";
    static final String BOOK = "book";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Shelf shelf = new Shelf();
    private Button pick, remote;
    private TextView status;
    private ListView list;
    private boolean onMac;
    private File directory;

    static String format(String name) {
        int dot = name.lastIndexOf('.');
        return dot == -1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean supported(String ext) {
        return "pdf".equals(ext) || "txt".equals(ext) || "md".equals(ext);
    }

    private static final class Book {
        final String name;
        final String id; // null for an offline copy

        Book(String title, String id) {
            this.name = title;
            this.id = id;
        }
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        directory = getDir("books", MODE_PRIVATE);
        LinearLayout root = Ink.page(this, "书架");
        LinearLayout actions = Ink.row(this);
        pick = Ink.button(this, "导入文件", v -> chooseFile());
        remote = Ink.button(this, "从 Mac 下载", v -> {
            if (onMac) showLocal();
            else showMac();
        });
        actions.addView(pick, Ink.share());
        LinearLayout.LayoutParams right = Ink.share();
        right.leftMargin = Ink.dp(this, 10);
        actions.addView(remote, right);
        root.addView(actions);
        status = Ink.text(this, "", 15, false);
        int pad = Ink.dp(this, 12);
        status.setPadding(0, pad, 0, pad);
        root.addView(status);
        list = new ListView(this);
        list.setAdapter(shelf);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Book book = shelf.getItem(position);
            if (book.id == null) open(book.name);
            else copy(book, null);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Book book = shelf.getItem(position);
            if (book.id != null) return false;
            new AlertDialog.Builder(this).setTitle("删除本机副本？")
                    .setMessage(book.name + "\n原始文件会保留。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (dialog, which) -> remove(book.name)).show();
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        showLocal();
    }

    @Override protected void onResume() {
        super.onResume();
        shelf.notifyDataSetChanged();
    }

    @Override protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }

    private void open(String name) {
        startActivity(new Intent(this, ReaderActivity.class).putExtra(BOOK, name));
    }

    private void chooseFile() {
        // Some document providers classify Markdown as application/octet-stream.
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(intent, PICK_BOOK);
        } catch (ActivityNotFoundException e) {
            status.setText("系统没有文件选择器，请使用「从 Mac 下载」。");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_BOOK && result == RESULT_OK && data != null && data.getData() != null) {
            copy(null, data.getData());
        }
    }

    private String localTitle(Uri uri) throws IOException {
        String[] cols = { OpenableColumns.DISPLAY_NAME };
        try (Cursor rows = getContentResolver().query(uri, cols, null, null, null)) {
            if (rows != null && rows.moveToFirst() && rows.getString(0) != null) {
                String title = rows.getString(0);
                if (supported(format(title))) return title;
            }
        }
        throw new IOException("请选择 PDF、TXT 或 MD 文件。");
    }

    // Import either a document URI or a Mac book. Publish only a complete copy.
    private void copy(Book book, Uri uri) {
        runIo(book == null ? "正在导入…" : "正在下载…", () -> {
            String title = (book == null ? localTitle(uri) : book.name)
                    .replace('/', '／').replace('\\', '＼');
            File tmp = File.createTempFile("import-", ".part", directory);
            try {
                if (book == null) {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException("无法读取所选文件。");
                        Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    }
                } else {
                    Api.download(this, "/v1/books/" + Uri.encode(book.id), tmp);
                }
                File target = new File(directory, title);
                int dot = title.lastIndexOf('.');
                for (int n = 2; target.exists(); n++) {
                    target = new File(directory, title.substring(0, dot) + " (" + n + ")" + title.substring(dot));
                }
                Files.move(tmp.toPath(), target.toPath());
                String name = target.getName();
                return () -> {
                    showLocal();
                    if (!isFinishing()) open(name);
                };
            } finally {
                tmp.delete();
            }
        });
    }

    private void remove(String name) {
        runIo("正在删除…", () -> {
            Files.delete(new File(directory, name).toPath());
            SharedPreferences prefs = progress();
            SharedPreferences.Editor edit = prefs.edit().remove(name).remove(name + "/label");
            if (name.equals(prefs.getString(LAST_BOOK, null))) edit.remove(LAST_BOOK);
            edit.apply();
            return this::showLocal;
        });
    }

    private void showLocal() {
        runIo("正在打开书架…", () -> {
            File[] files = directory.listFiles(f -> f.isFile() && supported(format(f.getName())));
            if (files == null) throw new IOException("无法读取本机书架。");
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
            ArrayList<Book> books = new ArrayList<>();
            for (File f : files) books.add(new Book(f.getName(), null));
            return () -> display(books, false, books.isEmpty()
                    ? "书架是空的。可导入 PDF 或 UTF-8 编码的 TXT、MD 文件。"
                    : "本机  ·  " + books.size() + " 本     长按删除副本");
        });
    }

    private void showMac() {
        if (!Api.configured(this)) {
            status.setText("请先在桌面设置 Mac 地址和令牌。");
            return;
        }
        runIo("正在读取 Mac 书架…", () -> {
            JSONArray items = Api.get(this, "/v1/books").getJSONArray("books");
            ArrayList<Book> books = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                String title = item.getString("title");
                String ext = item.getString("format").toLowerCase(Locale.ROOT);
                if (!supported(ext)) continue;
                if (!ext.equals(format(title))) title += "." + ext;
                books.add(new Book(title, item.getString("id")));
            }
            return () -> display(books, true, books.isEmpty()
                    ? "Mac 书架是空的。请在 Mac 上添加 PDF、TXT 或 MD。"
                    : "Mac  ·  " + books.size() + " 本     点选下载并阅读");
        });
    }

    private void display(ArrayList<Book> books, boolean mac, String caption) {
        onMac = mac;
        remote.setText(mac ? "返回本机书架" : "从 Mac 下载");
        status.setText(caption);
        shelf.books = books;
        shelf.notifyDataSetChanged();
        list.setSelection(0);
    }

    private interface Job {
        Runnable execute() throws Exception;
    }

    private void runIo(String label, Job job) {
        enable(false);
        status.setText(label);
        io.execute(() -> {
            try {
                finishIo(job.execute());
            } catch (Exception e) {
                finishIo(() -> status.setText("操作失败 · " + e.getMessage()));
            }
        });
    }

    private void enable(boolean enabled) {
        pick.setEnabled(enabled);
        remote.setEnabled(enabled);
        list.setEnabled(enabled);
    }

    private void finishIo(Runnable action) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            enable(true);
            action.run();
        });
    }

    private SharedPreferences progress() {
        return getSharedPreferences(PROGRESS, MODE_PRIVATE);
    }

    private final class Shelf extends BaseAdapter {
        ArrayList<Book> books = new ArrayList<>();

        @Override public int getCount() { return books.size(); }
        @Override public Book getItem(int position) { return books.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convert, ViewGroup parent) {
            LinearLayout row = (LinearLayout) convert;
            if (row == null) {
                row = Ink.column(LibraryActivity.this);
                int pad = Ink.dp(LibraryActivity.this, 14);
                row.setPadding(0, pad, 0, pad);
                row.addView(Ink.text(LibraryActivity.this, "", 20, true));
                row.addView(Ink.text(LibraryActivity.this, "", 14, false));
            }
            Book book = getItem(position);
            String ext = format(book.name);
            String extra = book.id == null ? progress().getString(book.name + "/label", "未读") : "下载";
            ((TextView) row.getChildAt(0)).setText(book.name.substring(0, book.name.lastIndexOf('.')));
            ((TextView) row.getChildAt(1)).setText(ext.toUpperCase(Locale.ROOT) + "   ·   " + extra);
            return row;
        }
    }
}
