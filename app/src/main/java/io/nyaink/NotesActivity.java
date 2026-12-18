package io.nyaink;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;

/** Offline notebook. A page only leaves the device when the user sends it. */
public final class NotesActivity extends Activity {
    private Notebook book;
    private SharedPreferences position;
    private int page, total;
    private Paper paper;
    private Button pen, rubber, undo, upload, previous, next;
    private TextView counter;
    private boolean erasing, sending, hasStrokes;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        book = new Notebook(this);
        position = getSharedPreferences("notebook", MODE_PRIVATE);
        total = position.getInt("total", 1);
        LinearLayout root = Ink.page(this, "手写便签");
        LinearLayout tools = Ink.row(this);
        pen = button(tools, "写字", 1, v -> selectTool(false));
        rubber = button(tools, "橡皮", 1, v -> selectTool(true));
        undo = button(tools, "撤销", 1, v -> undoStroke());
        upload = button(tools, "发送到 Mac", 1.8f, v -> sendPage());
        root.addView(tools);
        paper = new Paper(this);
        root.addView(paper, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout nav = Ink.row(this);
        previous = button(nav, "上一页", 1, v -> open(page - 1));
        counter = Ink.text(this, "", 14, true);
        counter.setGravity(Gravity.CENTER);
        nav.addView(counter, new LinearLayout.LayoutParams(0, -1, 1));
        next = button(nav, "下一页", 1, v -> open(page + 1));
        button(nav, "新建页", 1, v -> open(total + 1));
        root.addView(nav);
        selectTool(false);
        open(position.getInt("page", 1));
    }

    private Button button(LinearLayout row, String label, float weight, View.OnClickListener action) {
        Button b = Ink.button(this, label, action);
        b.setPadding(0, 0, 0, 0);
        b.setSingleLine();
        b.setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Ink.dp(this, 46), weight);
        if (row.getChildCount() > 0) params.leftMargin = Ink.dp(this, 4);
        row.addView(b, params);
        return b;
    }

    private void selectTool(boolean erase) {
        erasing = erase;
        pen.setBackgroundColor(erase ? Ink.PAPER : Ink.BLACK);
        pen.setTextColor(erase ? Ink.BLACK : Ink.PAPER);
        rubber.setBackgroundColor(erase ? Ink.BLACK : Ink.PAPER);
        rubber.setTextColor(erase ? Ink.PAPER : Ink.BLACK);
        pen.setSelected(!erase);
        rubber.setSelected(erase);
    }

    private void open(int number) {
        paper.finishStroke();
        page = number;
        total = Math.max(total, page);
        position.edit().putInt("page", page).putInt("total", total).apply();
        counter.setText(page + " / " + total);
        previous.setEnabled(page > 1);
        next.setEnabled(page < total);
        paper.reload();
    }

    private void updateTools() {
        undo.setEnabled(hasStrokes);
        upload.setEnabled(hasStrokes && !sending);
        upload.setText(sending ? "发送中" : "发送到 Mac");
    }

    private void undoStroke() {
        paper.finishStroke();
        try {
            book.getWritableDatabase().delete("strokes",
                    "id=(SELECT MAX(id) FROM strokes WHERE page=?)", new String[]{String.valueOf(page)});
            paper.reload();
        } catch (SQLiteException ex) {
            message("撤销失败，请检查本机存储");
        }
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void sendPage() {
        if (!Api.configured(this)) {
            message("请先在设置中连接 Mac，笔记已保存在本机");
            return;
        }
        paper.finishStroke();
        final int number = page;
        // Snapshot on the UI thread so edits or page turns cannot change the upload.
        Bitmap snapshot = Bitmap.createBitmap(Paper.W, Paper.H, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(snapshot);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(paper.ink, 0, 0, null);
        sending = true;
        updateTools();
        new Thread(() -> {
            String result;
            try {
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                if (!snapshot.compress(Bitmap.CompressFormat.PNG, 100, png)) {
                    throw new IOException("无法生成图片");
                }
                Api.uploadNote(getApplicationContext(), png.toByteArray());
                result = "第 " + number + " 页已发送到 Mac";
            } catch (Exception ex) {
                result = "第 " + number + " 页发送失败，笔记仍在本机";
            } finally {
                snapshot.recycle();
            }
            String notice = result;
            runOnUiThread(() -> {
                if (!isDestroyed()) {
                    sending = false;
                    updateTools();
                    message(notice);
                }
            });
        }, "note-upload").start();
    }

    private void turn(int direction) {
        int target = page + direction;
        if (paper.pointer < 0 && target >= 1 && target <= total) open(target);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return PageKeys.handle(event, this::turn) || super.dispatchKeyEvent(event);
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.getRepeatCount() == 0) turn(code == KeyEvent.KEYCODE_VOLUME_UP ? -1 : 1);
            return true;
        }
        return super.onKeyDown(code, event);
    }

    @Override protected void onPause() {
        paper.finishStroke();
        super.onPause();
    }

    @Override protected void onDestroy() {
        book.close();
        super.onDestroy();
    }

    // Each row holds one completed stroke: eraser flag then (x, y, width) float triples.
    // Undo after restart uses exactly the same data as live drawing.
    private static final class Notebook extends SQLiteOpenHelper {
        Notebook(Context context) { super(context, "notebook.db", null, 1); }
        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE strokes (id INTEGER PRIMARY KEY, page INTEGER, data BLOB)");
            db.execSQL("CREATE INDEX strokes_page ON strokes(page)");
        }
        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
    }

    private final class Paper extends View {
        // Fixed page coordinates preserve handwriting across screen sizes and rotation.
        static final int W = 825, H = 960;
        final Bitmap ink = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(ink);
        final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint ruling = new Paint(Paint.ANTI_ALIAS_FLAG);
        final PorterDuffXfermode clear = new PorterDuffXfermode(PorterDuff.Mode.CLEAR);
        final ArrayList<float[]> stroke = new ArrayList<>();
        float scale, left, top, lastX, lastY;
        int pointer = -1;
        boolean eraseStroke, stylus;

        Paper(Context context) {
            super(context);
            brush.setColor(Color.BLACK);
            brush.setStrokeCap(Paint.Cap.ROUND);
            ruling.setColor(Color.LTGRAY);
            ruling.setTextSize(30);
            ruling.setStrokeWidth(2);
            ruling.setTextAlign(Paint.Align.CENTER);
            setContentDescription("手写区域，可使用手指或电磁笔书写，每笔自动保存");
        }

        @Override protected void onSizeChanged(int width, int height, int oldW, int oldH) {
            scale = Math.min((float) width / W, (float) height / H);
            left = (width - W * scale) / 2;
            top = (height - H * scale) / 2;
        }

        @Override protected void onDraw(Canvas out) {
            out.save();
            out.translate(left, top);
            out.scale(scale, scale);
            for (int y = 64; y < H; y += 64) out.drawLine(0, y, W, y, ruling);
            if (!hasStrokes && pointer < 0) {
                ruling.setColor(Color.DKGRAY);
                out.drawText("用手指或电磁笔书写，自动保存在本机", W / 2f, 45, ruling);
                ruling.setColor(Color.LTGRAY);
            }
            out.drawBitmap(ink, 0, 0, null);
            out.restore();
        }

        void reload() {
            ink.eraseColor(Color.TRANSPARENT);
            try (Cursor cursor = book.getReadableDatabase().rawQuery(
                    "SELECT data FROM strokes WHERE page=? ORDER BY id", new String[]{String.valueOf(page)})) {
                hasStrokes = cursor.getCount() != 0;
                while (cursor.moveToNext()) {
                    ByteBuffer data = ByteBuffer.wrap(cursor.getBlob(0));
                    brush.setXfermode(data.get() != 0 ? clear : null);
                    while (data.hasRemaining()) {
                        boolean first = data.position() == 1;
                        drawPoint(data.getFloat(), data.getFloat(), data.getFloat(), first);
                    }
                }
            }
            invalidate();
            updateTools();
        }

        void finishStroke() {
            if (pointer < 0) return;
            pointer = -1;
            ByteBuffer data = ByteBuffer.allocate(1 + stroke.size() * 3 * Float.BYTES);
            data.put((byte) (eraseStroke ? 1 : 0));
            for (float[] p : stroke) data.putFloat(p[0]).putFloat(p[1]).putFloat(p[2]);
            stroke.clear();
            ContentValues row = new ContentValues();
            row.put("page", page);
            row.put("data", data.array());
            try {
                book.getWritableDatabase().insertOrThrow("strokes", null, row);
                hasStrokes = true;
                updateTools();
            } catch (SQLiteException ex) {
                message("这一笔未保存，请检查本机存储");
                reload();
            }
        }

        private void drawPoint(float x, float y, float width, boolean first) {
            brush.setStrokeWidth(width);
            if (first) canvas.drawPoint(x, y, brush);
            else canvas.drawLine(lastX, lastY, x, y, brush);
            lastX = x;
            lastY = y;
        }

        private void sample(float viewX, float viewY, float pressure) {
            float x = (viewX - left) / scale, y = (viewY - top) / scale;
            float width = eraseStroke ? 36 : stylus ? 2 + 5 * Math.min(1, pressure) : 5;
            drawPoint(x, y, width, stroke.isEmpty());
            stroke.add(new float[]{x, y, width});
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (event.getX() < left || event.getX() >= left + W * scale ||
                        event.getY() < top || event.getY() >= top + H * scale) return false;
                int tool = event.getToolType(0);
                stylus = tool == MotionEvent.TOOL_TYPE_STYLUS;
                eraseStroke = erasing || tool == MotionEvent.TOOL_TYPE_ERASER;
                if (eraseStroke && !hasStrokes) return false;
                brush.setXfermode(eraseStroke ? clear : null);
                pointer = event.getPointerId(0);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                pointer = -1;
                stroke.clear();
                reload();
                return true;
            }
            if (pointer < 0) return true;
            int i = event.findPointerIndex(pointer);
            if (i < 0 || action == MotionEvent.ACTION_POINTER_DOWN ||
                    (action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() != i)) return true;
            for (int h = 0; h < event.getHistorySize(); h++) {
                sample(event.getHistoricalX(i, h), event.getHistoricalY(i, h), event.getHistoricalPressure(i, h));
            }
            sample(event.getX(i), event.getY(i), event.getPressure(i));
            invalidate();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) finishStroke();
            return true;
        }
    }
}
