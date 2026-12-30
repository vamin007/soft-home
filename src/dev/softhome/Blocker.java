package dev.softhome;

import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;

/**
 * Knows the addresses that serve ads and trackers, and what counts as the same website. The list is about
 * 140,000 names, so each is kept as five bytes of its hash, in order: 0.7 megabytes, searched in eighteen
 * steps. The odds of a good address sharing those bytes with a bad one are one in eight million.
 */
final class Blocker {
    private static final int SIZE = 5;
    /** Endings under which people register names, besides the plain ones: bbc.co.uk is a site, co.uk is not. */
    private static final String SECOND = " co com net org gov edu ac ne or go ";

    private final byte[] list;

    Blocker(byte[] list) {
        this.list = list;
    }

    /** True for an ad server, and for anything below one. */
    boolean blocks(String host) {
        String h = clean(host);
        while (h.indexOf('.') > 0) {
            if (has(hash(h))) return true;
            h = h.substring(h.indexOf('.') + 1);
        }
        return false;
    }

    private boolean has(long want) {
        int lo = 0, hi = list.length / SIZE - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long v = 0;
            for (int i = 0; i < SIZE; i++) v = v << 8 | list[mid * SIZE + i] & 255;
            if (v == want) return true;
            if (v < want) lo = mid + 1;
            else hi = mid - 1;
        }
        return false;
    }

    /** The file the app carries, made from a list of names. */
    static byte[] pack(Collection<String> hosts) {
        long[] all = new long[hosts.size()];
        int n = 0;
        for (String h : hosts) all[n++] = hash(clean(h));
        Arrays.sort(all);
        byte[] out = new byte[n * SIZE];
        for (int i = 0; i < n; i++) for (int k = 0; k < SIZE; k++) out[i * SIZE + k] = (byte) (all[i] >> 8 * (SIZE - 1 - k));
        return out;
    }

    /** FNV-1a, with its bits stirred once more because only some of them are kept. */
    private static long hash(String s) {
        long h = 0xcbf29ce484222325L;
        for (byte b : s.getBytes(Charset.forName("UTF-8"))) h = (h ^ b & 255) * 0x100000001b3L;
        h = (h ^ h >>> 33) * 0xff51afd7ed558ccdL;
        return (h ^ h >>> 33) >>> 64 - 8 * SIZE;
    }

    private static String clean(String host) {
        String h = host == null ? "" : host.toLowerCase(Locale.US);
        return h.endsWith(".") ? h.substring(0, h.length() - 1) : h;
    }

    /** The website a host belongs to: www.bbc.co.uk and news.bbc.co.uk are both bbc.co.uk. */
    static String site(String host) {
        String h = clean(host);
        if (h.matches("[0-9.]+") || h.indexOf(':') >= 0) return h;
        String[] part = h.split("\\.");
        int n = part.length;
        if (n <= 2) return h;
        boolean three = part[n - 1].length() == 2 && SECOND.contains(" " + part[n - 2] + " ");
        return (three ? part[n - 3] + "." : "") + part[n - 2] + "." + part[n - 1];
    }

    static boolean same(String a, String b) {
        return !clean(a).isEmpty() && site(a).equals(site(b));
    }

    /**
     * Is a page about to be replaced by one nobody asked for? A page that hasn't been clicked may send its visitor
     * on, as short links do, and so may what a followed link leads to. But after a click, a jump to a website that
     * the link under the pointer doesn't name is an ad taking the page's place.
     */
    static boolean takeover(String site, String to, boolean clicked, boolean going, String link) {
        return clicked && !going && !same(to, site) && !same(to, link);
    }
}
