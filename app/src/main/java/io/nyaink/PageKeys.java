package io.nyaink;

import android.view.KeyEvent;

import java.util.function.IntConsumer;

/** The T1B sends CHANNEL keys and withholds the release after a system long press. */
final class PageKeys {
    static boolean handle(KeyEvent event, IntConsumer turn) {
        int direction;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
                direction = -1;
                break;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                direction = 1;
                break;
            default:
                return false;
        }
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            turn.accept(direction);
        }
        return true;
    }
}
