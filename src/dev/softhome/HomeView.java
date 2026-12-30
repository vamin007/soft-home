package dev.softhome;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

/** Shows the page and passes the remote's keys on to it. */
public class HomeView extends View {
    private final DroidPen pen = new DroidPen();
    private final Store store;
    private final boolean overlay;
    private boolean held;

    HomeView(Context c, boolean overlay) {
        super(c);
        this.overlay = overlay;
        store = Store.get(c);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        store.views.add(this);
        requestFocus();
    }

    @Override
    protected void onDetachedFromWindow() {
        store.views.remove(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (store.covered && !overlay) return;       // the overlay is on top, so save the work
        boolean moving = store.ui.step(SystemClock.uptimeMillis());
        c.save();
        c.scale(getWidth() / 1920f, getHeight() / 1080f);
        pen.c = c;
        store.ui.draw(pen);
        c.restore();
        if (moving) postInvalidateOnAnimation();
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent e) {
        Ui ui = store.ui;
        boolean first = e.getRepeatCount() == 0;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                ui.move(Ui.LEFT);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                ui.move(Ui.UP);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                ui.move(Ui.RIGHT);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                ui.move(Ui.DOWN);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (first) {
                    held = false;
                    e.startTracking();
                } else if (e.isLongPress() && !held) {
                    held = true;
                    ui.hold();
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (first) ui.back();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (first) ui.hold();
                return true;
            case KeyEvent.KEYCODE_DEL:
                ui.erase();
                return true;
            default:
                int letter = e.getUnicodeChar();
                if (letter < ' ' || !ui.typing()) return super.onKeyDown(key, e);
                ui.type(String.valueOf((char) letter));
                return true;
        }
    }

    @Override
    public boolean onKeyUp(int key, KeyEvent e) {
        if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (e.isTracking() && !held) store.ui.ok();
            return true;
        }
        return key == KeyEvent.KEYCODE_BACK || super.onKeyUp(key, e);
    }
}
