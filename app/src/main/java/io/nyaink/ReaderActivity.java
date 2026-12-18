package io.nyaink;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only the worker touches the document. No speculative rendering or page animations. */
public final class ReaderActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ImageView paper;
    private TextView progress;
    private Button previous, next;
    private File book;
    private SharedPreferences prefs;
    private boolean rendering, isPdf;
    private long position;
    private PdfRenderer pdf;
    private TextPages text;

    static final class Page {
        final Bitmap image;
        final String label;
        final long position;
        final boolean hasPrevious, hasNext;

        Page(Bitmap image, String label, long position, boolean hasPrevious, boolean hasNext) {
            this.image = image;
            this.label = label;
            this.position = position;
            this.hasPrevious = hasPrevious;
            this.hasNext = hasNext;
        }
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String name = getIntent().getStringExtra(LibraryActivity.BOOK);
        book = new File(getDir("books", MODE_PRIVATE), name);
        isPdf = "pdf".equals(LibraryActivity.format(name));
        prefs = getSharedPreferences(LibraryActivity.PROGRESS, MODE_PRIVATE);
        position = prefs.getLong(name, 0);

        LinearLayout root = Ink.base(this);
        LinearLayout header = Ink.row(this);
        TextView back = Ink.action(this, "书架", 17, v -> finish());
        back.setCompoundDrawablesWithIntrinsicBounds(R.drawable.back, 0, 0, 0);
        header.addView(back);
        TextView title = Ink.text(this, name, 18, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setPadding(Ink.dp(this, 14), 0, 0, 0);
        header.addView(title, Ink.share());
        root.addView(header);

        paper = new ImageView(this);
        paper.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        paper.setContentDescription("阅读页，点按翻到下一页");
        paper.setOnClickListener(v -> turn(1));
        LinearLayout.LayoutParams sheet = new LinearLayout.LayoutParams(-1, 0, 1);
        sheet.topMargin = sheet.bottomMargin = Ink.dp(this, 10);
        root.addView(paper, sheet);

        LinearLayout controls = Ink.row(this);
        previous = Ink.button(this, "上一页", v -> turn(-1));
        next = Ink.button(this, "下一页", v -> turn(1));
        previous.setEnabled(false);
        next.setEnabled(false);
        progress = Ink.text(this, "正在打开…", 16, false);
        progress.setGravity(Gravity.CENTER);
        controls.addView(previous, Ink.share());
        controls.addView(progress, Ink.share());
        controls.addView(next, Ink.share());
        root.addView(controls);

        paper.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) turn(0);
        });
    }

    private void turn(int direction) {
        if (rendering || (direction > 0 && !next.isEnabled())
                || (direction < 0 && !previous.isEnabled())) return;
        int width = paper.getWidth(), height = paper.getHeight();
        if (width == 0 || height == 0) return;
        rendering = true;
        long current = position;
        worker.execute(() -> {
            try {
                Page page;
                if (isPdf) {
                    page = renderPdf(current + direction, width, height);
                } else {
                    if (text == null) text = new TextPages(book, Ink.dp(this, 20));
                    page = text.render(current, direction, width, height);
                }
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    rendering = false;
                    if (paper.getWidth() != width || paper.getHeight() != height) {
                        turn(0);
                        return;
                    }
                    paper.setImageBitmap(page.image);
                    progress.setText(page.label);
                    previous.setEnabled(page.hasPrevious);
                    next.setEnabled(page.hasNext);
                    position = page.position;
                    prefs.edit().putLong(book.getName(), position)
                            .putString(LibraryActivity.LAST_BOOK, book.getName())
                            .putString(book.getName() + "/label", page.label).apply();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    rendering = false;
                    new android.app.AlertDialog.Builder(this)
                            .setTitle("无法打开这一页")
                            .setMessage(isPdf ? "请确认 PDF 完整且未加密。" : "请确认文件是 UTF-8 编码的非空文本。")
                            .setPositiveButton("返回书架", (d, which) -> finish())
                            .setCancelable(false).show();
                });
            }
        });
    }

    private Page renderPdf(long target, int width, int height) throws IOException {
        if (pdf == null) {
            ParcelFileDescriptor fd = ParcelFileDescriptor.open(book, ParcelFileDescriptor.MODE_READ_ONLY);
            try {
                pdf = new PdfRenderer(fd); // Takes ownership on success.
            } catch (IOException | RuntimeException e) {
                fd.close();
                throw e;
            }
        }
        int count = pdf.getPageCount();
        if (count == 0) throw new IOException("PDF 没有页面");
        int index = (int) Math.min(Math.max(0, target), count - 1);
        try (PdfRenderer.Page page = pdf.openPage(index)) {
            float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
            Bitmap bitmap = Bitmap.createBitmap(Math.round(page.getWidth() * scale),
                    Math.round(page.getHeight() * scale), Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return new Page(bitmap, (index + 1) + " / " + count, index, index > 0, index + 1 < count);
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (PageKeys.handle(event, this::turn)) return true;
        int direction;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
                direction = -1;
                break;
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                direction = 1;
                break;
            default:
                return super.dispatchKeyEvent(event);
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) turn(direction);
        return true;
    }

    @Override protected void onDestroy() {
        worker.execute(() -> {
            if (pdf != null) pdf.close();
        });
        worker.shutdown();
        super.onDestroy();
    }
}
