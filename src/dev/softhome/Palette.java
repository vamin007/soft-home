package dev.softhome;

/** Soft Home's colours, and the maths for blending them. Colours are ARGB ints. */
final class Palette {
    final boolean dark;
    final int base;   // the page
    final int panel;  // tiles without art, white tiles turned dark, messages
    final int on;     // the strongest text
    final int body;   // longer text
    final int rest;   // quiet text

    Palette(boolean dark) {
        this.dark = dark;
        base = dark ? 0xFF0D0E10 : 0xFFF2F3F4;
        panel = dark ? 0xFF1B1D20 : 0xFFDFE1E4;
        on = dark ? 0xFFF2F3F4 : 0xFF0D0E10;
        body = dark ? 0xFFD5D8DA : 0xFF33373B;
        rest = dark ? 0xFFA3A8AD : 0xFF5B6066;
    }

    /** From a to b. The result is opaque. */
    static int mix(int a, int b, float t) {
        t = t < 0 ? 0 : t > 1 ? 1 : t;
        int out = 255;
        for (int s = 16; s >= 0; s -= 8) {
            int from = a >> s & 255;
            out = out << 8 | Math.round(from + ((b >> s & 255) - from) * t);
        }
        return out;
    }

    /** The same colour, this see-through: 0 is invisible, 1 is solid. */
    static int alpha(int c, float a) {
        return Math.round(255 * (a < 0 ? 0 : a > 1 ? 1 : a)) << 24 | c & 0xFFFFFF;
    }
}
