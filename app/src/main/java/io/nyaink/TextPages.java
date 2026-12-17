package io.nyaink;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * A book can be much larger than the heap on a 2 GB reader. Lay out a single
 * UTF-8 block at a time, and store the starting byte of the visible page.
 * Deterministic boundaries let us page backwards or resume without indexing
 * the whole book. Markdown is displayed as source text.
 */
final class TextPages {
    private static final int BLOCK = 32 * 1024;
    private final File file;
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<Integer> lines = new ArrayList<>();
    private final ArrayList<Long> offsets = new ArrayList<>();
    private final long length;
    private StaticLayout layout;
    private long start, end;
    private int layoutHeight;

    TextPages(File file, int fontSize) throws IOException {
        this.file = file;
        length = file.length();
        if (length == 0) throw new IOException("文件为空");
        paint.setTextSize(fontSize);
        paint.setColor(Ink.BLACK);
    }

    ReaderActivity.Page render(long position, int direction, int width, int height) throws IOException {
        if (position < start || position >= end || layout == null
                || layout.getWidth() != width || layoutHeight != height) {
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                long block = position / BLOCK;
                if (position >= boundary(input, block + 1)) block++;
                load(input, block, width, height);
            }
        }
        int page = 0;
        while (page + 1 < lines.size() && offsets.get(page + 1) <= position) page++;
        page += direction;
        if (page < 0 || page >= lines.size()) {
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                long block = (start + BLOCK - 1) / BLOCK;
                load(input, block + direction, width, height);
            }
            page = direction < 0 ? lines.size() - 1 : 0;
        }

        int top = layout.getLineTop(lines.get(page));
        boolean last = page + 1 == lines.size();
        int bottom = last ? layout.getHeight() : layout.getLineTop(lines.get(page + 1));
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Ink.PAPER);
        Canvas canvas = new Canvas(bitmap);
        canvas.clipRect(0, 0, width, bottom - top);
        canvas.translate(0, -top);
        layout.draw(canvas);
        long from = offsets.get(page);
        long to = last ? end : offsets.get(page + 1);
        return new ReaderActivity.Page(bitmap, (100 * to / length) + "%", from, from > 0, to < length);
    }

    // Prefer a nearby paragraph boundary. A long paragraph must still be
    // divided between complete UTF-8 code points.
    private long boundary(RandomAccessFile input, long block) throws IOException {
        long split = block * BLOCK;
        if (split == 0 || split >= length) return Math.min(length, split);
        byte[] tail = new byte[4097];
        input.seek(split - tail.length + 1);
        input.readFully(tail);
        for (int i = tail.length - 2; i >= 0; i--) {
            if (tail[i] == '\n') return split - (tail.length - 2 - i);
        }
        int after = tail.length - 1;
        while ((tail[after] & 0xc0) == 0x80 && after > 0) after--;
        return split - (tail.length - 1 - after);
    }

    private void load(RandomAccessFile input, long block, int width, int height) throws IOException {
        start = boundary(input, block);
        end = boundary(input, block + 1);
        byte[] bytes = new byte[(int) (end - start)];
        input.seek(start);
        input.readFully(bytes);
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setLineSpacing(0, 1.32f)
                .build();
        layoutHeight = height;
        lines.clear();
        offsets.clear();
        lines.add(0);
        offsets.add(start);
        int first = 0;
        long offset = start;
        for (int line = 1; line < layout.getLineCount(); line++) {
            int charIndex = layout.getLineStart(line);
            if (charIndex == text.length()) break;
            if (layout.getLineBottom(line) - layout.getLineTop(first) > height) {
                offset += text.substring(layout.getLineStart(first), charIndex)
                        .getBytes(StandardCharsets.UTF_8).length;
                lines.add(line);
                offsets.add(offset);
                first = line;
            }
        }
    }
}
