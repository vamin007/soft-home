package dev.softhome;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.Log;
import java.nio.ByteBuffer;

/** Draws on a Canvas. */
final class DroidPen implements Pen {
    private static final int SMOOTH = Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG;
    private static final int LETTERS = Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG;
    private static final Typeface[] FACES = {
            Typeface.create("sans-serif-light", Typeface.NORMAL), Typeface.DEFAULT, Typeface.create("sans-serif-light", Typeface.NORMAL)};
    private static final Paint RULER = new Paint(LETTERS);
    private static final Bitmap[] light = new Bitmap[2];     // for wide and upright tiles

    Canvas c;
    private final Paint fill = new Paint(SMOOTH), line = new Paint(SMOOTH), letters = new Paint(LETTERS);
    private final Paint picture = new Paint(SMOOTH), band = new Paint(SMOOTH);
    private final RectF r = new RectF();
    private final Matrix place = new Matrix();
    /** A slanted band of light, 100 units wide. */
    private final Shader beam = new LinearGradient(0, 0, 100, 35,
            new int[]{0x00FFFFFF, 0x54FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);

    DroidPen() {
        line.setStyle(Paint.Style.STROKE);
        band.setShader(beam);
    }

    static void fonts(AssetManager assets) {
        String[] files = {"light.ttf", "regular.ttf", "display.ttf"};
        for (int i = 0; i < files.length; i++) {
            try {
                FACES[i] = Typeface.createFromAsset(assets, files[i]);
            } catch (RuntimeException e) {
                Log.w("SoftHome", "font " + files[i], e);
            }
        }
    }

    private static void set(Paint p, float size, int face) {
        p.setTypeface(FACES[face]);
        p.setTextSize(size);
        p.setLetterSpacing(face == DISPLAY ? -0.024f : 0);
    }

    static Typeface face(int i) {
        return FACES[i];
    }

    static float measure(String s, float size, int face) {
        set(RULER, size, face);
        return RULER.measureText(s);
    }

    @Override
    public void clear(int color) {
        c.drawColor(color);
    }

    @Override
    public void box(float x, float y, float w, float h, float round, int color) {
        fill.setColor(color);
        r.set(x, y, x + w, y + h);
        if (round <= 0) c.drawRect(r, fill);
        else c.drawRoundRect(r, round, round, fill);
    }

    @Override
    public void frame(float x, float y, float w, float h, float round, float thick, int color) {
        line.setColor(color);
        line.setStrokeWidth(thick);
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, round, round, line);
    }

    @Override
    public void line(float x0, float y0, float x1, float y1, float thick, int color) {
        line.setColor(color);
        line.setStrokeWidth(thick);
        line.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0, y0, x1, y1, line);
    }

    @Override
    public void ring(float x, float y, float radius, float thick, int color) {
        line.setColor(color);
        line.setStrokeWidth(thick);
        c.drawCircle(x, y, radius, line);
    }

    @Override
    public void text(String s, float x, float y, float size, int color, int face, int align) {
        set(letters, size, face);
        letters.setColor(color);
        letters.setTextAlign(align == LEFT ? Paint.Align.LEFT : align == CENTER ? Paint.Align.CENTER : Paint.Align.RIGHT);
        c.drawText(s, x, y, letters);
    }

    @Override
    public void image(Object image, float x, float y, float w, float h, float alpha) {
        if (!(image instanceof Bitmap)) return;
        picture.setColor(0xFF000000);
        picture.setAlpha(Math.round(255 * Math.max(0, Math.min(1, alpha))));
        r.set(x, y, x + w, y + h);
        c.drawBitmap((Bitmap) image, null, r, picture);
    }

    @Override
    public void glow(float x, float y, float w, float h, int color, float alpha) {
        int tall = h > w ? 1 : 0, gw = Art.glowW(h > w), gh = Art.glowH(h > w);
        if (light[tall] == null) {
            light[tall] = Bitmap.createBitmap(gw, gh, Bitmap.Config.ALPHA_8);
            light[tall].copyPixelsFromBuffer(ByteBuffer.wrap(Art.glow(h > w)));
        }
        float kx = w / (gw - 2 * Art.GLOW_PAD), ky = h / (gh - 2 * Art.GLOW_PAD);
        picture.setColor(Palette.alpha(color, alpha));        // the bitmap only has alpha, so this is its colour
        r.set(x - Art.GLOW_PAD * kx, y - Art.GLOW_PAD * ky, x + w + Art.GLOW_PAD * kx, y + h + Art.GLOW_PAD * ky);
        c.drawBitmap(light[tall], null, r, picture);
    }

    @Override
    public void shine(float x, float y, float w, float h, float round, float at) {
        float wide = w * 0.55f;
        place.setScale(wide / 100, wide / 100);
        place.postTranslate(x - wide + (w + wide) * at, y);
        beam.setLocalMatrix(place);
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, round, round, band);
    }
}
