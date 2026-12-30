package dev.softhome;

/** What Soft Home draws with: a Canvas on the stick, a picture file in the preview. */
interface Pen {
    int LIGHT = 0, REGULAR = 1, DISPLAY = 2;
    int LEFT = 0, CENTER = 1, RIGHT = 2;

    void clear(int color);

    /** A filled box with corners of radius r. */
    void box(float x, float y, float w, float h, float r, int color);

    /** The outline of a box, drawn on its edge. */
    void frame(float x, float y, float w, float h, float r, float thick, int color);

    void line(float x0, float y0, float x1, float y1, float thick, int color);

    void ring(float x, float y, float r, float thick, int color);

    /** One line of text. y is the baseline. */
    void text(String s, float x, float y, float size, int color, int face, int align);

    /** A picture stretched over a box. */
    void image(Object image, float x, float y, float w, float h, float alpha);

    /** Light spilling out from behind a tile of this size. */
    void glow(float x, float y, float w, float h, int color, float alpha);

    /** A band of light part of the way across a box: at 0 it hasn't reached it, at 1 it has left. */
    void shine(float x, float y, float w, float h, float r, float at);
}
