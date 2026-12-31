package dev.softhome;

/**
 * The browser's pointer, steered with the arrow keys the way a console's browser is steered with its stick.
 * An arrow only knows down and up, so how long it is held stands in for how far a stick is pushed: a tap
 * moves a few pixels, and holding it gets faster for a second. Pushing against an edge scrolls the page.
 * In pixels of a 1920x1080 screen.
 */
final class Pointer {
    static final int W = 1920, H = 1080;
    private static final float SLOW = 240, FAST = 1500, RAMP = 1000;     // pixels a second, and milliseconds
    private static final float NUDGE = 12;                               // the least a tap moves it
    private static final float PUSH = 400;                               // milliseconds against the top of a page

    float x = W / 2f, y = H / 2f;
    /** How far the page has to scroll after the last step. */
    float scrollX, scrollY;

    private int dx, dy;
    private boolean down;
    private float held, owed, last, pushed;

    /** An arrow goes down. Turning a corner keeps some of the speed, and turning round starts again. */
    void press(int dx, int dy) {
        if (down && dx == this.dx && dy == this.dy) return;
        boolean corner = down && dx * this.dx + dy * this.dy == 0;
        held = corner ? held * 0.5f : 0;
        this.dx = dx;
        this.dy = dy;
        down = true;
        owed = NUDGE;
        pushed = y == 0 ? PUSH : 0;                                      // a new press at the edge means it
    }

    /** That arrow comes up. One that was replaced by another has nothing to say any more. */
    void release(int dx, int dy) {
        if (dx == this.dx && dy == this.dy) down = false;
    }

    /** Lets go of everything, for when another window takes the keys. */
    void stop() {
        down = false;
        owed = 0;
    }

    boolean moving() {
        return down || owed > 0;
    }

    /** Moves on by this many milliseconds. */
    void step(float ms) {
        scrollX = scrollY = 0;
        if (!moving()) return;
        ms = Math.max(0, Math.min(50, ms));
        last = ms;
        held += ms;
        float way = (SLOW + (FAST - SLOW) * Art.smooth(held / RAMP)) * ms / 1000;
        if (!down) way = Math.min(way, owed);
        owed = Math.max(0, owed - way);
        float toX = x + dx * way, toY = y + dy * way;
        x = Math.max(0, Math.min(W - 1, toX));
        y = Math.max(0, Math.min(H - 1, toY));
        scrollX = toX - x;
        scrollY = toY - y;
    }

    /**
     * After a step: true when the pointer is being pushed past the top of the page, which brings the address bar.
     * That takes a new press at the edge, or holding on for a moment, and happens once for each press. While the
     * page can still scroll up, it does that instead.
     */
    boolean past(boolean top) {
        if (scrollY >= 0) return false;
        pushed = top ? pushed + last : 0;
        if (pushed < PUSH) return false;
        pushed = Float.NEGATIVE_INFINITY;
        return true;
    }

    /** Something on the page did scroll, so the push starts again. */
    void yielded() {
        pushed = 0;
    }
}
