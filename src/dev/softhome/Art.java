package dev.softhome;

import java.util.Arrays;

/**
 * Turns an app's own artwork into the two pictures Soft Home draws: a rounded tile, and a wide cover
 * that melts into the page. Pure pixel maths with no Android in it, so the same code runs on the
 * stick and in the preview on a computer. Pixels are ARGB ints, not premultiplied.
 */
final class Art {
    /** Tiles are 320x180 on screen, posters 180x270. This is their size when focused, so they stay sharp. */
    static final int TILE_W = 352, TILE_H = 198, POSTER_W = 198, POSTER_H = 297;
    /** Covers are the size of the screen. Anything smaller is stretched to it, and a logo's edges go soft. */
    static final int COVER_W = 1920, COVER_H = 1080;
    static final int GLOW_PAD = 24;
    /** Used when an app's art has no colour to speak of. */
    static final int NEUTRAL = 0xFFB4BCC6;

    private static final Runnable NOTHING = new Runnable() {
        @Override
        public void run() {
        }
    };

    /** How much of the softness of an enlarged edge is taken out again. At 1.1 an edge is about two pixels wide. */
    private static final float STEEP = 1.1f;
    /** How far along an edge its steps are averaged out, in pixels of the small picture. */
    private static final float REACH = 3;

    /** Small icons aren't blown up more than this. */
    private static final float MOST = 4;

    /** The part of the cover the artwork fills: the top right, 1280x720 on screen. */
    private static final int AW = COVER_W * 2 / 3, AH = COVER_H * 2 / 3, AX = COVER_W - AW;

    final int w, h;
    final int[] px;
    final boolean clear;   // see-through behind the logo
    final boolean wide;    // a 16:9 banner rather than a square icon
    final boolean tall;    // a movie poster
    final boolean light;   // the logo sits on white, or is white itself when it is see-through
    final boolean black;   // the same with something close to black
    final int accent;      // the strongest colour, for the glow

    Art(int[] src, int sw, int sh) {
        int x0 = sw, y0 = sh, x1 = -1, y1 = -1;
        for (int y = 0, i = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++, i++) {
                if (src[i] >>> 24 > 100) {
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                }
            }
        }
        if (x1 < 0 || x1 - x0 == sw - 1 && y1 - y0 == sh - 1) {
            px = src;
            w = sw;
            h = sh;
        } else {
            w = x1 - x0 + 1;
            h = y1 - y0 + 1;
            px = new int[w * h];
            for (int y = 0; y < h; y++) System.arraycopy(src, (y + y0) * sw + x0, px, y * w, w);
        }

        int in = Math.min(Math.min(w, h) - 1, Math.min(w, h) / 40 + 1), holes = 0;
        long[] rim = new long[4];
        for (int i = 0; i < 64; i++) {
            float t = 0.2f + 0.6f * i / 63;
            int x = (int) (t * (w - 1)), y = (int) (t * (h - 1));
            holes += add(rim, px[y * w + in]) + add(rim, px[y * w + w - 1 - in]);
            holes += add(rim, px[in * w + x]) + add(rim, px[(h - 1 - in) * w + x]);
        }
        clear = holes > 64;      // a round logo touches the middle of each side, so half of these are solid
        int back = mean(rim);
        float shape = w / (float) h;
        wide = !clear && shape > 1.5f && shape < 2.1f;
        tall = !clear && shape < 0.85f;
        int hi = Math.max(red(back), Math.max(green(back), blue(back)));
        int lo = Math.min(red(back), Math.min(green(back), blue(back)));
        light = clear ? mostly(px, 190, 256) : lo > 190 && hi - lo < 30;
        black = clear ? mostly(px, 0, 70) : hi < 60;
        accent = strongest(px, !tall);
    }

    /** True if most of a logo is a shade of grey within this range. */
    private static boolean mostly(int[] px, int from, int to) {
        int solid = 0, in = 0;
        for (int c : px) {
            if (c >>> 24 < 128) continue;
            solid++;
            int hi = Math.max(red(c), Math.max(green(c), blue(c))), lo = Math.min(red(c), Math.min(green(c), blue(c)));
            if (lo >= from && hi < to) in++;
        }
        return in > 0.6f * solid;
    }

    /** The app's tile, with rounded corners. On a dark page, white tiles are turned dark. */
    int[] tile(boolean dark, int panel, float radius) {
        return round(scene(TILE_W, TILE_H, 1, dark, panel, NOTHING), TILE_W, TILE_H, dark, radius);
    }

    /** An upright tile for a movie. A poster fills it, and is cropped a little if its shape is different. */
    int[] poster(boolean dark, int panel, float radius) {
        int[] out;
        if (!tall) {
            out = scene(POSTER_W, POSTER_H, 1, dark, panel, NOTHING);
        } else {
            float fill = Math.max(POSTER_W / (float) w, POSTER_H / (float) h);
            int pw = Math.max(POSTER_W, Math.round(w * fill)), ph = Math.max(POSTER_H, Math.round(h * fill));
            int[] pic = resize(px, w, h, pw, ph);
            out = new int[POSTER_W * POSTER_H];
            for (int y = 0; y < POSTER_H; y++) {
                System.arraycopy(pic, (y + (ph - POSTER_H) / 2) * pw + (pw - POSTER_W) / 2, out, y * POSTER_W, POSTER_W);
            }
        }
        return round(out, POSTER_W, POSTER_H, dark, radius);
    }

    /** A website's tile: its icon, with corners like an app's on a phone, above the place for its name. */
    int[] badge(boolean dark, float radius) {
        int[] out = wall(TILE_W, TILE_H, dark);
        float fit = Math.min(100f / Math.max(w, h), MOST);
        int pw = Math.max(1, Math.round(w * fit)), ph = Math.max(1, Math.round(h * fit));
        int[] pic = enlarge(clear ? logo(dark) : px, w, h, pw, ph, NOTHING);
        int ox = (TILE_W - pw) / 2, oy = Math.round(TILE_H * 0.41f - ph / 2f);
        for (int y = 0; y < ph; y++) {
            for (int x = 0; x < pw; x++) {
                int c = pic[y * pw + x], at = (y + oy) * TILE_W + x + ox;
                out[at] = Palette.mix(out[at], c, (c >>> 24) / 255f * (clear ? 1 : clamp(inside(x, y, pw, ph, 22))));
            }
        }
        return round(out, TILE_W, TILE_H, dark, radius);
    }

    /** How far this pixel is inside a box with round corners. */
    private static float inside(int x, int y, int W, int H, float radius) {
        float dx = Math.max(0, Math.max(radius - x - 0.5f, x + 0.5f - (W - radius)));
        float dy = Math.max(0, Math.max(radius - y - 0.5f, y + 0.5f - (H - radius)));
        if (dx == 0 && dy == 0) return Math.min(Math.min(x, W - 1 - x), Math.min(y, H - 1 - y)) + 1;
        return radius + 0.5f - (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static int[] round(int[] out, int W, int H, boolean dark, float radius) {
        for (int y = 0, i = 0; y < H; y++) {
            float shade = 1.05f - 0.13f * y / H;
            for (int x = 0; x < W; x++, i++) {
                float in = inside(x, y, W, H, radius), rim = clamp(2.5f - in) * (dark ? 0.15f - 0.09f * y / H : 0.10f);
                out[i] = Palette.alpha(Palette.mix(scale(out[i], shade), dark ? 0xFFFFFFFF : 0xFF000000, rim), clamp(in));
            }
        }
        return out;
    }

    /**
     * The full-screen background for this app: its art at the top right, melting into the page
     * towards the app's name on the left and the rows below. The page itself takes on the app's
     * colour. On a dark page the art adds light, so black art leaves no hole; on a light page it
     * adds ink, so white art leaves no patch. Art made for the other kind of page is turned over.
     */
    int[] cover(boolean dark, int base) {
        return cover(dark, base, NOTHING);
    }

    /** The same, for a thread that has other things to do: pause runs every few rows, because this takes seconds. */
    int[] cover(boolean dark, int base, Runnable pause) {
        return background(dark, base, accent, this, pause);
    }

    /** The same page with nobody's art on it. */
    static int[] page(boolean dark, int base, int accent) {
        return background(dark, base, accent, null, NOTHING);
    }

    /** The art at the size it has on a cover. A logo without a background stays see-through. */
    private int[] banner(boolean dark, float[] top, Runnable pause) {
        if (clear) {
            float fit = Math.min(Math.min(AW * 0.70f / w, AH * 0.60f / h), MOST);
            int pw = Math.max(1, Math.round(w * fit)), ph = Math.max(1, Math.round(h * fit));
            int[] out = new int[AW * AH], pic = enlarge(logo(dark), w, h, pw, ph, pause);
            top[0] = 1;
            for (int y = 0; y < ph; y++) System.arraycopy(pic, y * pw, out, (y + (AH - ph) / 2) * AW + (AW - pw) / 2, pw);
            return out;
        }
        if (tall) return hung(pause);
        int[] out = scene(AW, AH, wide ? Math.min(1, 0.8f / Math.max(0.1f, span(pause))) : 0.72f, dark, 0xFF000000, pause);
        if (!dark && black) for (int i = 0; i < out.length; i++) out[i] = flip(out[i], 0xFF000000);
        top[0] = Math.max(top[0], hush(out, AW, AH, dark, pause));
        return out;
    }

    /** A poster in front of its own colours, which are out of focus. */
    private int[] hung(Runnable pause) {
        final int sw = 80, sh = 45;
        int rows = Math.max(sh, Math.round(h * sw / (float) w)), from = (rows - sh) / 3 * sw;
        float[] far = blur(Arrays.copyOfRange(resize(px, w, h, sw, rows), from, from + sw * sh), sw, sh), c = new float[3];
        int ph = Math.round(AH * 0.96f), pw = Math.round(w * ph / (float) h), ox = (AW - pw) / 2;
        int[] out = new int[AW * AH], pic = enlarge(px, w, h, pw, ph, pause);
        for (int y = 0, i = 0; y < AH; y++) {
            if (y % 16 == 0) pause.run();
            for (int x = 0; x < AW; x++, i++) {
                sample(far, sw, x * (sw - 1.01f) / AW, y * (sh - 1.01f) / AH, c);
                out[i] = 0xFF000000 | byt(c[0] * 0.6f) << 16 | byt(c[1] * 0.6f) << 8 | byt(c[2] * 0.6f);
                if (x < ox || x >= ox + pw || y >= ph) continue;
                float edge = Math.min(Math.min(x - ox, ox + pw - 1 - x), ph - 1 - y) / (pw * 0.13f);
                out[i] = Palette.mix(out[i], pic[y * pw + x - ox], smooth(edge));
            }
        }
        return out;
    }

    /** A see-through logo's pixels. One that would vanish into the page is turned over. */
    private int[] logo(boolean dark) {
        if (dark ? !black : !light) return px;
        int[] out = new int[px.length];
        for (int i = 0; i < px.length; i++) out[i] = px[i] & 0xFF000000 | flip(px[i], 0xFF000000) & 0xFFFFFF;
        return out;
    }

    /**
     * Quietens a banner's own background, so that it glows on the page instead of glaring. On a dark page it
     * gets darker and the logo stays as bright as it was. On a light page it gets pale, and a white logo
     * takes the colour the background had. A photo has no such background, and is left alone.
     * Returns how much of the picture can show behind the clock now.
     */
    private static float hush(int[] p, int w, int h, boolean dark, Runnable pause) {
        float[] logo = apart(p, w, h, pause);
        long[] flat = new long[4], drawn = new long[4];
        double bright = 0;
        for (int i = 0; i < p.length; i++) {
            if (logo[i] > 0.9f) add(drawn, p[i]);
            if (logo[i] > 0.1f) continue;
            add(flat, p[i]);
            bright += shine(p[i]);
        }
        pause.run();
        if (flat[3] < 0.45f * p.length) return 0;
        int back = mean(flat), most = Math.max(red(back), Math.max(green(back), blue(back)));
        boolean lighter = drawn[3] == 0 || shine(mean(drawn)) > shine(back);
        bright /= flat[3];
        if (dark) {
            float dim = (float) Math.min(1, Math.min(Math.pow(0.075 / Math.max(0.001, bright), 1 / 2.2), 140.0 / Math.max(1, most)));
            if (!lighter) dim = Math.max(dim, 0.6f);           // a dark logo needs some light behind it
            for (int i = 0; i < p.length; i++) p[i] = scale(p[i], lighter ? dim + (1 - dim) * logo[i] : dim);
        } else if (bright < 0.6) {
            int ink = scale(back, (float) Math.min(1, Math.pow(0.16 / Math.max(0.001, bright), 1 / 2.2)));
            for (int i = 0; i < p.length; i++) {
                p[i] = Palette.mix(Palette.mix(p[i], 0xFFFFFFFF, 0.72f), lighter ? ink : p[i], logo[i]);
            }
        }
        return !dark ? 0.6f : lighter ? 0.7f : 0;
    }

    /**
     * Tells a logo from the background it sits on: 1 for the logo, 0 for the background. The background is
     * worked out from the colours along the four edges, so it can go from one colour to another.
     */
    private static float[] apart(int[] p, int w, int h, Runnable pause) {
        int in = Math.max(1, h / 180);
        int[] l = rim(p, in, w, h), r = rim(p, w - 1 - in, w, h), t = rim(p, in * w, 1, w), b = rim(p, (h - 1 - in) * w, 1, w);
        float[] out = new float[p.length];
        for (int y = 0, i = 0; y < h; y++) {
            if (y % 16 == 0) pause.run();
            float v = y / (h - 1f);
            for (int x = 0; x < w; x++, i++) {
                float u = x / (w - 1f), far = 0;
                for (int s = 0; s <= 16; s += 8) {
                    float across = (l[y] >> s & 255) * (1 - u) + (r[y] >> s & 255) * u, down = (t[x] >> s & 255) * (1 - v) + (b[x] >> s & 255) * v;
                    float corners = ((l[0] >> s & 255) * (1 - u) + (r[0] >> s & 255) * u) * (1 - v) + ((l[h - 1] >> s & 255) * (1 - u) + (r[h - 1] >> s & 255) * u) * v;
                    far = Math.max(far, Math.abs((p[i] >> s & 255) - (across + down - corners)));
                }
                out[i] = smooth((far - 24) / 60);
            }
        }
        return out;
    }

    /** How much of a banner's width its logo takes up. A photo has no logo, so that is 0. */
    private float span(Runnable pause) {
        float[] logo = apart(px, w, h, pause);
        int flat = 0, from = w, to = -1;
        for (int x = 0; x < w; x++) {
            int here = 0;
            for (int y = 0; y < h; y++) {
                float v = logo[y * w + x];
                if (v < 0.1f) flat++;
                if (v > 0.5f) here++;
            }
            if (here <= h / 60) continue;
            from = Math.min(from, x);
            to = x;
        }
        return flat < 0.45f * px.length || to < from ? 0 : 2 * Math.max(w / 2f - from, to + 1 - w / 2f) / w;
    }

    /** How bright a colour looks, from 0 to 1. */
    private static double shine(int c) {
        double r = red(c) / 255.0, g = green(c) / 255.0, b = blue(c) / 255.0;
        return 0.2126 * r * r * r + 0.7152 * g * g + 0.0722 * b * b;
    }

    private static int[] background(boolean dark, int base, int accent, Art of, Runnable pause) {
        final int sw = 80, sh = 45;
        final float fade = AW / 8f;
        float[] high = {dark ? 0.21f : 0.14f};                        // how much art shows behind the clock
        int[] sharp = of == null ? null : of.banner(dark, high, pause);
        boolean over = of != null && of.clear;
        pause.run();
        float[] soft = of == null ? null : blur(resize(sharp, AW, AH, sw, sh), sw, sh), art = new float[3];
        float[] showX = new float[COVER_W], moodX = new float[COVER_W], lampX = new float[COVER_W];
        for (int x = 0; x < COVER_W; x++) {
            float u = x * 1920f / COVER_W;                            // in screen pixels
            showX[x] = 1 - smooth((1330 - u) / 800);
            moodX[x] = bell((u - 1500) / 1150);
            lampX[x] = bell((u - 1290) / 1250);
        }
        int wash = Palette.mix(base, accent, dark ? 0.62f : 0.55f);
        float br = red(base), bg = green(base), bb = blue(base);
        float wr = red(wash) - br, wg = green(wash) - bg, wb = blue(wash) - bb;
        int[] out = new int[COVER_W * COVER_H];
        int grain = 1;
        for (int y = 0, i = 0; y < COVER_H; y++) {
            if (y % 16 == 0) pause.run();
            float v = y * 1080f / COVER_H, showY = 1 - smooth((v - 290) / 640), moodY = bell((v - 200) / 760) * (dark ? 0.40f : 0.42f);
            float top = smooth((v - 40) / 310), lampY = bell((v - 330) / 700);
            showY *= high[0] + (1 - high[0]) * top;                   // keeps the clock readable
            float sy = Math.min(sh - 1.001f, y * sh / (float) AH), edgeY = (AH - y) / fade;
            for (int x = 0; x < COVER_W; x++, i++) {
                float mood = moodX[x] * moodY, show = showX[x] * showY;
                grain = grain * 1664525 + 1013904223;                 // hides the steps between dark shades
                float noise = (grain >>> 24) / 255f - 0.5f;
                float r = br + wr * mood, g = bg + wg * mood, b = bb + wb * mood;
                if (sharp != null && show > 0.002f) {
                    sample(soft, sw, Math.max(0, Math.min(sw - 1.001f, (x - AX) * sw / (float) AW)), sy, art);
                    float ar = art[0], ag = art[1], ab = art[2];
                    if (over) {                                       // the logo itself, with a little light around it
                        int c = x >= AX && y < AH ? sharp[y * AW + x - AX] : 0;
                        float solid = (c >>> 24) / 255f * show, glow = (dark ? 0.35f : 0) * show;
                        r += art[0] * glow * (1 - r / 255);
                        g += art[1] * glow * (1 - g / 255);
                        b += art[2] * glow * (1 - b / 255);
                        r += (red(c) - r) * solid;
                        g += (green(c) - g) * solid;
                        b += (blue(c) - b) * solid;
                        show = 0;
                    } else if (x >= AX && y < AH) {
                        float edge = smooth(Math.min((x - AX) / fade, edgeY));
                        int c = sharp[y * AW + x - AX];
                        ar += (red(c) - ar) * edge;
                        ag += (green(c) - ag) * edge;
                        ab += (blue(c) - ab) * edge;
                    }
                    if (dark) {
                        show *= 0.62f + 0.38f * lampX[x] * lampY;
                        ar = (ar + art[0] * 0.22f * (1 - ar / 255)) * show;   // the logo spills a little light
                        ag = (ag + art[1] * 0.22f * (1 - ag / 255)) * show;
                        ab = (ab + art[2] * 0.22f * (1 - ab / 255)) * show;
                        r += ar - r * ar / 255;
                        g += ag - g * ag / 255;
                        b += ab - b * ab / 255;
                    } else {
                        r *= 1 - (1 - ar / 255) * show;
                        g *= 1 - (1 - ag / 255) * show;
                        b *= 1 - (1 - ab / 255) * show;
                    }
                }
                out[i] = 0xFF000000 | byt(r + noise) << 16 | byt(g + noise) << 8 | byt(b + noise);
            }
        }
        return out;
    }

    static int glowW(boolean tall) {
        return (tall ? 44 : 80) + 2 * GLOW_PAD;
    }

    static int glowH(boolean tall) {
        return (tall ? 66 : 45) + 2 * GLOW_PAD;
    }

    /** A soft light the shape of a tile, or of a poster, as alpha only. The tile sits GLOW_PAD inside it. */
    static byte[] glow(boolean tall) {
        int W = glowW(tall), H = glowH(tall);
        byte[] out = new byte[W * H];
        final float spread = 8.5f;
        for (int y = 0, i = 0; y < H; y++) {
            float v = rise((y + 0.5f - GLOW_PAD) / spread) - rise((y + 0.5f - H + GLOW_PAD) / spread);
            for (int x = 0; x < W; x++, i++) {
                float u = rise((x + 0.5f - GLOW_PAD) / spread) - rise((x + 0.5f - W + GLOW_PAD) / spread);
                out[i] = (byte) Math.round(255 * clamp((u * v - 0.004f) * 1.05f));
            }
        }
        return out;
    }

    // ---- putting a picture together

    /** The art on its own background, filling W x H with no gaps. A logo without one gets it in its own colour. */
    private int[] scene(int W, int H, float high, boolean dark, int floor, Runnable pause) {
        int[] out = clear ? wall(W, H, dark) : new int[W * H];
        int pw, ph;
        boolean fills = wide && W > H && high >= 1;
        if (fills) {
            pw = W;
            ph = H;
        } else if (clear) {
            float fit = Math.min(Math.min(W * 0.70f / w, H * 0.64f / h), MOST);
            pw = Math.max(1, Math.round(w * fit));
            ph = Math.max(1, Math.round(h * fit));
        } else {
            float fit = Math.min(Math.min(W / (float) w, H * high / h), MOST);
            pw = Math.max(1, Math.round(w * fit));
            ph = Math.max(1, Math.round(h * fit));
        }
        int[] pic = enlarge(clear ? logo(dark) : px, w, h, pw, ph, pause);
        int ox = (W - pw) / 2, oy = (H - ph) / 2;
        float feather = fills || clear ? 0 : Math.min(pw, ph) * 0.08f;
        if (!clear && !fills) {
            int in = Math.round(feather * 0.6f);
            int[] l = rim(pic, in, pw, ph), r = rim(pic, pw - 1 - in, pw, ph);
            int[] t = rim(pic, in * pw, 1, pw), b = rim(pic, (ph - 1 - in) * pw, 1, pw);
            for (int y = 0, i = 0; y < H; y++) {
                int py = Math.max(0, Math.min(ph - 1, y - oy));
                for (int x = 0; x < W; x++, i++) {
                    int px = Math.max(0, Math.min(pw - 1, x - ox));
                    int side = x < W / 2 ? l[py] : r[py], cap = y < H / 2 ? t[px] : b[px];
                    float outX = Math.max(ox - x, x - ox - pw + 1), outY = Math.max(oy - y, y - oy - ph + 1);
                    out[i] = outY <= 0 ? side : outX <= 0 ? cap : Palette.mix(cap, side, outX / (outX + outY));
                }
            }
        }
        for (int y = 0; y < ph; y++) {
            if (y % 16 == 0) pause.run();
            for (int x = 0; x < pw; x++) {
                int c = pic[y * pw + x], at = (y + oy) * W + x + ox;
                float a = (c >>> 24) / 255f;
                if (feather > 0) {
                    float edge = pw < W ? Math.min(x, pw - 1 - x) : feather;
                    if (ph < H) edge = Math.min(edge, Math.min(y, ph - 1 - y));
                    a *= smooth(edge / feather);
                }
                out[at] = Palette.mix(out[at], c, a);
            }
        }
        if (dark && light && !clear) for (int i = 0; i < out.length; i++) out[i] = flip(out[i], floor);
        return out;
    }

    /** A backdrop in the art's own colour. */
    private int[] wall(int W, int H, boolean dark) {
        float tint = accent == NEUTRAL && dark ? 0.24f : 0.44f;
        int above = Palette.mix(dark ? 0xFF17191D : 0xFFFFFFFF, accent, tint);
        int below = Palette.mix(dark ? 0xFF101215 : 0xFFFFFFFF, accent, tint * 0.36f);
        int[] out = new int[W * H];
        for (int i = 0; i < out.length; i++) out[i] = Palette.mix(above, below, i / W / (float) H);
        return out;
    }

    /**
     * The background colours along one line of a picture. Medians skip over a logo that reaches the
     * edge, and averaging those leaves no steps.
     */
    private static int[] rim(int[] p, int start, int step, int n) {
        int[] mid = new int[n], out = new int[n];
        int reach = Math.max(1, n / 3);
        for (int s = 0; s <= 16; s += 8) {
            int[] many = new int[256];                       // how often each shade is within reach
            int shade = 0, under = 0, to = 0;                // the median so far, and how many are below it
            for (int i = 0; i < n; i++) {
                for (; to < n && to <= i + reach; to++) {
                    int in = p[start + to * step] >> s & 255;
                    many[in]++;
                    if (in < shade) under++;
                }
                if (i > reach) {
                    int gone = p[start + (i - reach - 1) * step] >> s & 255;
                    many[gone]--;
                    if (gone < shade) under--;
                }
                int half = (to - Math.max(0, i - reach)) / 2;
                while (under > half) under -= many[--shade];
                while (under + many[shade] <= half) under += many[shade++];
                mid[i] |= 0xFF000000 | shade << s;
            }
        }
        for (int i = 0; i < n; i++) {
            long[] sum = new long[4];
            for (int k = Math.max(0, i - reach / 2); k <= Math.min(n - 1, i + reach / 2); k++) add(sum, mid[k]);
            out[i] = mean(sum);
        }
        return out;
    }

    /** Turns light into dark and dark into light, keeping each colour's hue. White becomes floor. */
    static int flip(int c, int floor) {
        int r = red(c), g = green(c), b = blue(c);
        int shift = 255 - Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
        return 0xFF000000 | lift(r + shift, red(floor)) << 16 | lift(g + shift, green(floor)) << 8 | lift(b + shift, blue(floor));
    }

    private static int lift(int v, int floor) {
        return floor + (255 - floor) * v / 255;
    }

    /** The colour that stands out most: vivid counts for more than large. A logo with many has none. */
    static int strongest(int[] px, boolean logo) {
        final int bins = 24;
        double[] weight = new double[bins];
        double[][] sum = new double[bins][3];
        int step = Math.max(1, px.length / 20000), seen = 0;
        for (int i = 0; i < px.length; i += step) {
            int c = px[i];
            if (c >>> 24 < 128) continue;
            seen++;
            int r = red(c), g = green(c), b = blue(c);
            int max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
            if (d < 20) continue;
            float hue = max == r ? (g - b) / (float) d + 6 : max == g ? (b - r) / (float) d + 2 : (r - g) / (float) d + 4;
            int k = (int) (hue % 6 * 4) % bins;
            double s = d / (double) max, v = max / 255.0, m = s * s * v * v;
            weight[k] += m;
            sum[k][0] += r * m;
            sum[k][1] += g * m;
            sum[k][2] += b * m;
        }
        int best = 0;
        for (int k = 1; k < bins; k++) if (weight[k] > weight[best]) best = k;
        if (seen == 0 || weight[best] / seen < 0.004) return NEUTRAL;
        double all = 0, near = 0;
        for (int k = 0; k < bins; k++) {
            all += weight[k];
            if (Math.min((k - best + bins) % bins, (best - k + bins) % bins) <= 3) near += weight[k];
        }
        if (logo && near < 0.8 * all) return NEUTRAL;
        double m = weight[best], r = sum[best][0] / m, g = sum[best][1] / m, b = sum[best][2] / m;
        double max = Math.max(r, Math.max(g, b)), up = Math.max(1, 205 / max);      // bright enough to glow
        double pale = 0.14 * max * up;                                              // and not neon
        return 0xFF000000 | byt((float) (r * up * 0.86 + pale)) << 16 | byt((float) (g * up * 0.86 + pale)) << 8
                | byt((float) (b * up * 0.86 + pale));
    }

    // ---- resampling

    /**
     * Enlarges a logo without the blur and the stair-steps of plain scaling. Along an edge, every pixel of
     * the small picture says how much of it each side covers. Smooth scaling keeps that, so the edge runs
     * where the two sides are even, and there the step from one to the other can be made sharp again. Before
     * that, each pixel is averaged with its neighbours along the edge, or the outline would look bumpy.
     */
    static int[] enlarge(int[] s, int sw, int sh, int dw, int dh, Runnable pause) {
        float steep = STEEP * Math.min(dw / (float) sw, dh / (float) sh);
        if (steep < 1) return resize(s, sw, sh, dw, dh);
        final int row = sw * 4;
        float[] p = new float[sh * row], lo = new float[p.length], hi = new float[p.length];
        for (int i = 0, o = 0; i < s.length; i++, o += 4) {
            float a = (s[i] >>> 24) / 255f;
            p[o] = 255 * a;
            p[o + 1] = red(s[i]) * a;
            p[o + 2] = green(s[i]) * a;
            p[o + 3] = blue(s[i]) * a;
        }
        for (int y = 0, i = 0; y < sh; y++) {            // the flat colours to either side of each pixel
            for (int x = 0; x < row; x++, i++) {
                float least = p[i], most = p[i];
                for (int j = Math.max(0, y - 1); j <= Math.min(sh - 1, y + 1); j++) {
                    for (int k = x >= 4 ? x - 4 : x; k <= Math.min(row - 1, x + 4); k += 4) {
                        least = Math.min(least, p[j * row + k]);
                        most = Math.max(most, p[j * row + k]);
                    }
                }
                lo[i] = least;
                hi[i] = most;
            }
        }
        int[] xs = new int[dw * 4], ys = new int[dh * 4], out = new int[dw * dh];
        float[] xk = soft(sw, dw, xs), yk = soft(sh, dh, ys), at = new float[row], under = new float[row], over = new float[row], c = new float[4];
        float[] way = along(p, sw, sh);
        // Rows of the plain enlargement, as far up and down as a pixel looks along its edge.
        final float far = REACH * Math.max(dw / (float) sw, dh / (float) sh);
        final int look = (int) Math.ceil(far) + 1, keep = 2 * look + 1;
        float[][] rows = new float[keep][dw * 4];
        int made = 0;
        for (int y = 0, o = 0; y < dh; y++) {
            if (y % 16 == 0) pause.run();
            for (; made < dh && made <= y + look; made++) {
                int a = ys[made * 4] * row, b = ys[made * 4 + 1] * row, d = ys[made * 4 + 2] * row, e = ys[made * 4 + 3] * row;
                float ka = yk[made * 5], kb = yk[made * 5 + 1], kd = yk[made * 5 + 2], ke = yk[made * 5 + 3];
                for (int x = 0; x < row; x++) at[x] = p[a + x] * ka + p[b + x] * kb + p[d + x] * kd + p[e + x] * ke;
                float[] line = rows[made % keep];
                for (int x = 0, i = 0; x < dw; x++) {
                    int q = xs[x * 4] * 4, r = xs[x * 4 + 1] * 4, t = xs[x * 4 + 2] * 4, u = xs[x * 4 + 3] * 4;
                    float kq = xk[x * 5], kr = xk[x * 5 + 1], kt = xk[x * 5 + 2], ku = xk[x * 5 + 3];
                    for (int k = 0; k < 4; k++, i++) line[i] = at[q + k] * kq + at[r + k] * kr + at[t + k] * kt + at[u + k] * ku;
                }
            }
            int b = ys[y * 4 + 1], d = ys[y * 4 + 2];
            float fy = yk[y * 5 + 4];
            for (int x = 0; x < row; x++) {
                under[x] = lo[b * row + x] + (lo[d * row + x] - lo[b * row + x]) * fy;
                over[x] = hi[b * row + x] + (hi[d * row + x] - hi[b * row + x]) * fy;
            }
            float[] here = rows[y % keep];
            for (int x = 0; x < dw; x++, o++) {
                int r = xs[x * 4 + 1] * 4, t = xs[x * 4 + 2] * 4;
                float fx = xk[x * 5 + 4], widest = 0;
                for (int i = 0; i < 4; i++) {
                    c[i] = here[x * 4 + i];
                    float l = under[r + i] + (under[t + i] - under[r + i]) * fx, m = over[r + i] + (over[t + i] - over[r + i]) * fx;
                    widest = Math.max(widest, m - l);
                }
                if (widest > 20) smooth(rows, keep, dw, dh, x, y, way, sw, xs[x * 4 + 1], xs[x * 4 + 2], b, d, fx, fy, far, c);
                for (int i = 0; i < 4; i++) {
                    float l = under[r + i] + (under[t + i] - under[r + i]) * fx, m = over[r + i] + (over[t + i] - over[r + i]) * fx;
                    float gap = m - l, v = c[i] < l ? l : c[i] > m ? m : c[i];
                    if (gap > 20) {                      // a small step is shading, not an edge
                        float part = (v - l) / gap, sharp = smooth((part - 0.5f) * steep + 0.5f);
                        v = l + gap * (part + (sharp - part) * Math.min(1, (gap - 20) / 50));
                    }
                    c[i] = v;
                }
                if (c[0] < 0.5f) continue;
                float un = 255 / c[0];
                out[o] = byt(c[0]) << 24 | byt(c[1] * un) << 16 | byt(c[2] * un) << 8 | byt(c[3] * un);
            }
        }
        return out;
    }

    /**
     * Which way the edges run around each pixel of a small picture: how much the colours change across, down
     * and both at once, added up over the pixels nearby (a structure tensor).
     */
    private static float[] along(float[] p, int w, int h) {
        float[] a = new float[w * h * 3], b = new float[a.length];
        for (int y = 0, o = 0; y < h; y++) {
            int up = Math.max(0, y - 1) * w, down = Math.min(h - 1, y + 1) * w;
            for (int x = 0; x < w; x++, o += 3) {
                int l = Math.max(0, x - 1), r = Math.min(w - 1, x + 1);
                for (int i = 0; i < 4; i++) {
                    float nw = p[(up + l) * 4 + i], ne = p[(up + r) * 4 + i], sw = p[(down + l) * 4 + i], se = p[(down + r) * 4 + i];
                    float gx = ne + se - nw - sw + 2 * (p[(y * w + r) * 4 + i] - p[(y * w + l) * 4 + i]);
                    float gy = sw + se - nw - ne + 2 * (p[(down + x) * 4 + i] - p[(up + x) * 4 + i]);
                    a[o] += gx * gx;
                    a[o + 1] += gx * gy;
                    a[o + 2] += gy * gy;
                }
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            int step = pass == 0 ? 3 : w * 3;
            for (int y = 0, o = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int at = pass == 0 ? x : y, last = pass == 0 ? w - 1 : h - 1;
                    for (int i = 0; i < 3; i++, o++) {
                        float sum = 0;
                        for (int k = -2; k <= 2; k++) sum += a[o + (Math.max(0, Math.min(last, at + k)) - at) * step] * (k == 0 ? 6 : k * k == 1 ? 4 : 1);
                        b[o] = sum / 16;
                    }
                }
            }
            float[] t = a;
            a = b;
            b = t;
        }
        return a;
    }

    /**
     * Averages a pixel with others on the same edge, which takes out the steps of the small picture. At a
     * corner the edges run every way, and it stays as it is.
     */
    private static void smooth(float[][] rows, int keep, int dw, int dh, int x, int y, float[] way, int sw, int x0, int x1, int y0, int y1,
            float fx, float fy, float far, float[] c) {
        float[] j = new float[3];
        for (int i = 0; i < 3; i++) {
            float t = way[(y0 * sw + x0) * 3 + i] * (1 - fx) + way[(y0 * sw + x1) * 3 + i] * fx;
            float b = way[(y1 * sw + x0) * 3 + i] * (1 - fx) + way[(y1 * sw + x1) * 3 + i] * fx;
            j[i] = t + (b - t) * fy;
        }
        float all = j[0] + j[2], apart = (float) Math.sqrt((j[0] - j[2]) * (j[0] - j[2]) + 4 * j[1] * j[1]);
        if (all < 1) return;
        float one = apart / all, reach = far * one * one;           // how much the edges agree
        if (reach < 0.7f) return;
        double turn = 0.5 * Math.atan2(2 * j[1], j[0] - j[2]);      // across the edge
        float dx = (float) -Math.sin(turn), dy = (float) Math.cos(turn), sum = 1;
        int n = (int) Math.ceil(reach);
        for (int k = 1; k <= n; k++) {
            float d = reach * k / n, u = d / reach, weight = 1 - 0.75f * u * u;
            for (int side = -1; side <= 1; side += 2) {
                float px = x + dx * d * side, py = y + dy * d * side;
                if (px < 0 || py < 0 || px >= dw - 1 || py >= dh - 1) continue;
                int ix = (int) px, iy = (int) py;
                float wx = px - ix, wy = py - iy;
                float[] top = rows[iy % keep], low = rows[(iy + 1) % keep];
                for (int i = 0; i < 4; i++) {
                    float t = top[ix * 4 + i] + (top[ix * 4 + 4 + i] - top[ix * 4 + i]) * wx, b = low[ix * 4 + i] + (low[ix * 4 + 4 + i] - low[ix * 4 + i]) * wx;
                    c[i] += (t + (b - t) * wy) * weight;
                }
                sum += weight;
            }
        }
        for (int i = 0; i < 4; i++) c[i] /= sum;
    }

    /** For each output position, the four inputs around it, their weights, and how far it is past the second. */
    private static float[] soft(int from, int to, int[] at) {
        float[] out = new float[to * 5];
        for (int i = 0; i < to; i++) {
            float mid = (i + 0.5f) * from / to - 0.5f, sum = 0;
            int first = (int) Math.floor(mid) - 1;
            for (int j = 0; j < 4; j++) {                // Mitchell's filter: smooth, with no ripples to speak of
                float t = Math.abs(mid - first - j);
                float k = t < 1 ? (7 * t * t * t - 12 * t * t + 16 / 3f) / 6 : t < 2 ? (-7 / 3f * t * t * t + 12 * t * t - 20 * t + 32 / 3f) / 6 : 0;
                sum += out[i * 5 + j] = k;
                at[i * 4 + j] = Math.max(0, Math.min(from - 1, first + j));
            }
            for (int j = 0; j < 4; j++) out[i * 5 + j] /= sum;
            out[i * 5 + 4] = mid - first - 1;
        }
        return out;
    }

    /** Catmull-Rom scaling, widened when shrinking so no pixel is skipped. Keeps few rows in memory. */
    static int[] resize(int[] s, int sw, int sh, int dw, int dh) {
        if (sw == dw && sh == dh) return s.clone();
        int[] xs = new int[dw], ys = new int[dh], out = new int[dw * dh];
        float[][] xk = kernel(sw, dw, xs), yk = kernel(sh, dh, ys), rows = new float[sh][];
        float[] sum = new float[dw * 4];
        for (int y = 0, o = 0; y < dh; y++) {
            Arrays.fill(sum, 0);
            for (int j = 0; j < yk[y].length; j++) {
                int at = Math.max(0, Math.min(sh - 1, ys[y] + j));
                if (rows[at] == null) rows[at] = across(s, at * sw, sw, xs, xk);
                float[] row = rows[at];
                float k = yk[y][j];
                for (int i = 0; i < sum.length; i++) sum[i] += row[i] * k;
            }
            for (int old = Math.min(sh, ys[y]) - 1; old >= 0 && rows[old] != null; old--) rows[old] = null;
            for (int i = 0; i < sum.length; i += 4, o++) {
                float a = sum[i];
                if (a < 0.5f) continue;
                float un = 255 / a;
                out[o] = byt(a) << 24 | byt(sum[i + 1] * un) << 16 | byt(sum[i + 2] * un) << 8 | byt(sum[i + 3] * un);
            }
        }
        return out;
    }

    private static float[] across(int[] s, int start, int sw, int[] xs, float[][] xk) {
        float[] row = new float[xs.length * 4];
        for (int x = 0, o = 0; x < xs.length; x++, o += 4) {
            float a = 0, r = 0, g = 0, b = 0;
            float[] ks = xk[x];
            for (int j = 0; j < ks.length; j++) {
                int c = s[start + Math.max(0, Math.min(sw - 1, xs[x] + j))];
                float k = ks[j], ca = c >>> 24, ka = k * ca / 255;
                a += k * ca;
                r += ka * (c >> 16 & 255);
                g += ka * (c >> 8 & 255);
                b += ka * (c & 255);
            }
            row[o] = a;
            row[o + 1] = r;
            row[o + 2] = g;
            row[o + 3] = b;
        }
        return row;
    }

    /** The weights for each output position. at[i] is the first input position it reads. */
    private static float[][] kernel(int from, int to, int[] at) {
        float step = from / (float) to, wide = Math.max(1, step);
        float[][] all = new float[to][];
        for (int i = 0; i < to; i++) {
            float mid = (i + 0.5f) * step - 0.5f;
            int lo = (int) Math.ceil(mid - 2 * wide), hi = (int) Math.floor(mid + 2 * wide);
            float[] k = new float[hi - lo + 1];
            float sum = 0;
            for (int j = 0; j < k.length; j++) {
                float t = Math.abs(lo + j - mid) / wide;
                k[j] = t < 1 ? 1 - 2.5f * t * t + 1.5f * t * t * t : t < 2 ? 2 - 4 * t + 2.5f * t * t - 0.5f * t * t * t : 0;
                sum += k[j];
            }
            for (int j = 0; j < k.length; j++) k[j] /= sum;
            at[i] = lo;
            all[i] = k;
        }
        return all;
    }

    /** Three box blurs, close to a Gaussian. Returns r, g, b floats. */
    private static float[] blur(int[] src, int w, int h) {
        float[] a = new float[w * h * 3], b = new float[a.length];
        for (int i = 0; i < src.length; i++) {
            a[i * 3] = red(src[i]);
            a[i * 3 + 1] = green(src[i]);
            a[i * 3 + 2] = blue(src[i]);
        }
        final int reach = 4;
        for (int pass = 0; pass < 6; pass++) {
            boolean flat = pass % 2 == 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float r = 0, g = 0, bl = 0;
                    for (int k = -reach; k <= reach; k++) {
                        int sx = flat ? Math.max(0, Math.min(w - 1, x + k)) : x;
                        int sy = flat ? y : Math.max(0, Math.min(h - 1, y + k));
                        int at = (sy * w + sx) * 3;
                        r += a[at];
                        g += a[at + 1];
                        bl += a[at + 2];
                    }
                    int at = (y * w + x) * 3;
                    b[at] = r / (2 * reach + 1);
                    b[at + 1] = g / (2 * reach + 1);
                    b[at + 2] = bl / (2 * reach + 1);
                }
            }
            float[] t = a;
            a = b;
            b = t;
        }
        return a;
    }

    private static void sample(float[] s, int w, float x, float y, float[] out) {
        int x0 = (int) x, y0 = (int) y, at = (y0 * w + x0) * 3, below = at + w * 3;
        float fx = x - x0, fy = y - y0;
        for (int i = 0; i < 3; i++) {
            float t = s[at + i] + (s[at + 3 + i] - s[at + i]) * fx;
            float b = s[below + i] + (s[below + 3 + i] - s[below + i]) * fx;
            out[i] = t + (b - t) * fy;
        }
    }

    // ---- small helpers

    private static int add(long[] sum, int c) {
        if (c >>> 24 < 128) return 1;
        sum[0] += red(c);
        sum[1] += green(c);
        sum[2] += blue(c);
        sum[3]++;
        return 0;
    }

    private static int mean(long[] s) {
        return s[3] == 0 ? NEUTRAL : 0xFF000000 | (int) (s[0] / s[3]) << 16 | (int) (s[1] / s[3]) << 8 | (int) (s[2] / s[3]);
    }

    private static int scale(int c, float k) {
        return 0xFF000000 | byt(red(c) * k) << 16 | byt(green(c) * k) << 8 | byt(blue(c) * k);
    }

    static float smooth(float t) {
        t = clamp(t);
        return t * t * (3 - 2 * t);
    }

    private static float bell(float t) {
        return (float) Math.exp(-t * t);
    }

    private static float rise(float t) {
        return 1 / (1 + (float) Math.exp(-1.7f * t));
    }

    private static float clamp(float t) {
        return t < 0 ? 0 : t > 1 ? 1 : t;
    }

    private static int byt(float v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f);
    }

    private static int red(int c) {
        return c >> 16 & 255;
    }

    private static int green(int c) {
        return c >> 8 & 255;
    }

    private static int blue(int c) {
        return c & 255;
    }
}
