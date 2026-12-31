package dev.softhome;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tile and cover of every app and bookmark. Making them takes some seconds each, so they are made
 * once, kept as files, and made again only when the app is updated. Tiles stay in memory because the
 * Home button has to feel instant. Covers are big, so only the last few do.
 *
 * Everything here is called on the main thread. The work happens on one background thread, the most
 * urgent first.
 */
final class Pictures {
    private static final int KEEP = 3;            // covers in memory, 8.3 MB each
    private static final int STYLE = 4;           // goes up when Art changes, so that everything is made again
    /**
     * What goes first: tiles on the page, because they take a tenth of the time of a cover; the cover that
     * is being looked at; everything that will be on the page soon; and covers that may be needed one day.
     */
    private static final int TILE = 0, COVER = 1, SOON = 2, LATER = 3;

    private interface Job {
        Bitmap make() throws Exception;
    }

    /** Thrown to give up a cover that was made ahead of time, when something is needed at once. */
    private static final class Stopped extends RuntimeException {
    }

    private static final class Task {
        final String name;
        final Runnable run;
        int when;
        long wanted = SystemClock.uptimeMillis();     // when the page last asked for it

        Task(String name, int when, Runnable run) {
            this.name = name;
            this.when = when;
            this.run = run;
        }
    }

    private final Context ctx;
    private final Runnable changed;
    private final File dir, marks;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> tiles = new HashMap<>();
    private final LinkedHashMap<String, Bitmap> covers = new LinkedHashMap<>(8, 0.75f, true);
    private final Set<String> asked = new HashSet<>();
    private final List<Task> waiting = new ArrayList<>();                            // guarded by itself
    private volatile Set<String> known = new HashSet<>();                            // what the files we keep start with
    private volatile long drawn;                  // when the page last asked for anything
    private boolean unsaved;                      // a cover waits to be written; worker thread only
    private Palette look;
    private int era;                              // goes up when the look changes, so late pictures are dropped

    Pictures(Context ctx, Runnable changed) {
        this.ctx = ctx;
        this.changed = changed;
        dir = new File(ctx.getFilesDir(), "art");
        marks = Web.marks(ctx);
        Thread worker = new Thread("pictures") {
            @Override
            public void run() {
                work();
            }
        };
        worker.setDaemon(true);
        worker.start();
    }

    void look(Palette p) {
        if (look != null && look.dark == p.dark) return;
        look = p;
        era++;
        tiles.clear();
        covers.clear();
        asked.clear();
        synchronized (waiting) {
            waiting.clear();
        }
    }

    /** What the files of an item start with. */
    private static String start(Item a) {
        return a.key() + "." + a.code + ".v" + STYLE + ".";
    }

    private String name(Item a, String kind) {
        return start(a) + (look.dark ? "dark" : "light") + kind;
    }

    /** True for a bookmark that has no picture, because there is none or it hasn't arrived yet. */
    private static boolean bare(Item a) {
        return a instanceof Mark && a.code == 0;
    }

    private static boolean movie(Item a) {
        return a instanceof Mark && ((Mark) a).movie;
    }

    Bitmap tile(Item a) {
        drawn = SystemClock.uptimeMillis();
        return tile(a, TILE);
    }

    private Bitmap tile(final Item a, int when) {
        if (bare(a)) return null;
        final String name = name(a, ".tile");
        Bitmap b = tiles.get(name);
        if (b != null) return b;
        final Palette p = look;
        final boolean movie = movie(a);
        ask(name, new Job() {
            @Override
            public Bitmap make() throws Exception {
                Bitmap out = load(name);
                if (out == null) {
                    Art art = art(a);
                    int[] px = movie ? art.poster(p.dark, p.panel, 20) : a instanceof Mark ? art.badge(p.dark, 20) : art.tile(p.dark, p.panel, 20);
                    out = save(name, Bitmap.createBitmap(px, movie ? Art.POSTER_W : Art.TILE_W, movie ? Art.POSTER_H : Art.TILE_H, Bitmap.Config.ARGB_8888));
                }
                out.setHasMipMap(true);                      // the search page draws it very small
                int[] px = new int[out.getWidth() * out.getHeight()];
                out.getPixels(px, 0, out.getWidth(), 0, 0, out.getWidth(), out.getHeight());
                final int accent = Art.strongest(px, !movie);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        a.accent = accent;
                    }
                });
                return out;
            }
        }, tiles, when);
        return null;
    }

    Bitmap cover(final Item a) {
        if (bare(a)) return page(a.accent);
        drawn = SystemClock.uptimeMillis();
        final String name = name(a, ".cover");
        Bitmap b = covers.get(name);
        if (b != null) return b;
        final Palette p = look;
        ask(name, new Job() {
            @Override
            public Bitmap make() throws Exception {
                Bitmap out = load(name);
                return out != null ? out : later(name, solid(art(a).cover(p.dark, p.base, tilesFirst)));
            }
        }, covers, COVER);
        return null;
    }

    Bitmap page(final int accent) {
        drawn = SystemClock.uptimeMillis();
        final String name = "page " + Integer.toHexString(accent);
        Bitmap b = covers.get(name);
        if (b != null) return b;
        final Palette p = look;
        ask(name, new Job() {
            @Override
            public Bitmap make() {
                return solid(Art.page(p.dark, p.base, accent));          // so quick that a file isn't worth it
            }
        }, covers, COVER);
        return null;
    }

    /** Makes the pictures of what is on show ahead of time, and deletes those of what has gone. */
    void prepare(List<Item> shown, List<Item> all) {
        Set<String> keep = new HashSet<>();
        for (Item a : all) {
            keep.add(start(a));
            if (a instanceof Mark) keep.add(a.key());
        }
        known = keep;
        synchronized (waiting) {
            for (Iterator<Task> i = waiting.iterator(); i.hasNext(); ) if (i.next().when == LATER) i.remove();
        }
        for (Item a : shown) tile(a, SOON);
        final Palette p = look;
        for (final Item a : shown) {
            if (bare(a)) continue;
            final String name = name(a, ".cover");
            put(new Task(name + " ahead", LATER, new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!new File(dir, name).exists()) save(name, solid(art(a).cover(p.dark, p.base, giveWay)));
                    } catch (Stopped e) {
                        put(new Task(name + " ahead", LATER, this));
                    } catch (Exception | OutOfMemoryError e) {
                        Log.w("SoftHome", "cover for " + a.key(), e);
                    }
                }
            }));
        }
        put(new Task("tidy", LATER, new Runnable() {
            @Override
            public void run() {
                tidy();
            }
        }));
    }

    /** Another app is in front: give back what isn't needed to come back quickly. */
    void rest(Item first) {
        String keep = first == null ? "" : name(first, ".cover");
        for (Iterator<String> i = covers.keySet().iterator(); i.hasNext(); ) if (!i.next().equals(keep)) i.remove();
    }

    private void ask(final String name, final Job job, final Map<String, Bitmap> into, int when) {
        if (!asked.add(name)) {
            hurry(name, when);
            return;
        }
        if (when == COVER) forget();
        final int now = era;
        put(new Task(name, when, new Runnable() {
            @Override
            public void run() {
                Bitmap made = null;
                try {
                    made = job.make();
                } catch (Exception | OutOfMemoryError e) {
                    Log.w("SoftHome", "picture " + name, e);
                }
                final Bitmap b = made;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now != era || b == null) return;     // a picture that failed isn't asked for again
                        asked.remove(name);
                        into.put(name, b);
                        if (into == covers && covers.size() > KEEP) covers.remove(covers.keySet().iterator().next());
                        changed.run();
                    }
                });
            }
        }));
    }

    /** Something that is waiting already has been asked for again. */
    private void hurry(String name, int when) {
        synchronized (waiting) {
            for (Task t : waiting) {
                if (!t.name.equals(name)) continue;
                t.when = Math.min(t.when, when);
                if (when < SOON) t.wanted = SystemClock.uptimeMillis();
            }
        }
    }

    /** Drops covers nobody is waiting for any more, because the focus has already moved on. */
    private void forget() {
        synchronized (waiting) {
            for (Iterator<Task> i = waiting.iterator(); i.hasNext(); ) {
                Task t = i.next();
                if (t.when != COVER) continue;
                asked.remove(t.name);
                i.remove();
            }
        }
    }

    private void put(Task t) {
        synchronized (waiting) {
            waiting.add(t);
            waiting.notify();
        }
    }

    private void work() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE);
        while (true) {
            synchronized (waiting) {
                while (waiting.isEmpty()) {
                    try {
                        waiting.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            run(LATER);
        }
    }

    /** Does the most urgent thing that is waiting, if it is at least this urgent. */
    private boolean run(int least) {
        Task next = null;
        synchronized (waiting) {
            int best = least + 1;
            for (Task t : waiting) {
                int when = t.when < SOON && t.wanted < drawn - 150 ? SOON : t.when;      // that page has gone
                if (when >= best) continue;
                best = when;
                next = t;
            }
            waiting.remove(next);
        }
        if (next == null) return false;
        long began = SystemClock.elapsedRealtime();
        next.run.run();
        Log.i("SoftHome", next.name + " took " + (SystemClock.elapsedRealtime() - began) + " ms");
        return true;
    }

    /** Runs often while the cover that is being looked at is made. */
    private final Runnable tilesFirst = new Runnable() {
        @Override
        public void run() {
            while (Pictures.this.run(TILE)) {
                // there may be more
            }
        }
    };

    /** Runs often while a cover is made ahead of time. Two at once would take too much memory. */
    private final Runnable giveWay = new Runnable() {
        @Override
        public void run() {
            synchronized (waiting) {
                for (Task t : waiting) if (t.when < LATER) throw new Stopped();
            }
        }
    };

    // ---- files

    private Bitmap load(String name) {
        File f = new File(dir, name);
        if (!f.exists()) return null;
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        if (b == null) f.delete();           // broken, so it is made again
        return b;
    }

    private Bitmap save(String name, Bitmap b) {
        dir.mkdirs();
        File f = new File(dir, name), half = new File(dir, name + ".half");
        try {
            OutputStream out = new FileOutputStream(half);
            boolean ok = b.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
            if (!ok || !half.renameTo(f)) half.delete();
        } catch (IOException e) {
            Log.w("SoftHome", "keeping " + name, e);
            half.delete();
        }
        return b;
    }

    /**
     * Shows a new cover first and writes it to its file afterwards, which takes two seconds. Only one
     * waits at a time, because they are big.
     */
    private Bitmap later(final String name, final Bitmap b) {
        if (unsaved) return save(name, b);
        unsaved = true;
        put(new Task(name + " file", SOON, new Runnable() {
            @Override
            public void run() {
                unsaved = false;
                save(name, b);
            }
        }));
        return b;
    }

    private static Bitmap solid(int[] px) {
        Bitmap b = Bitmap.createBitmap(px, Art.COVER_W, Art.COVER_H, Bitmap.Config.ARGB_8888);
        b.setHasAlpha(false);
        return b;
    }

    /** Deletes pictures of what is gone, has been updated, or was made by an older Soft Home. */
    private void tidy() {
        Set<String> keep = known;
        String[] all = dir.list(), own = marks.list();
        if (all != null) {
            for (String name : all) {
                boolean mine = false;
                for (String k : keep) mine |= name.startsWith(k) && !name.endsWith(".half");
                if (!mine) new File(dir, name).delete();
            }
        }
        if (own != null) for (String id : own) if (!keep.contains(id.replace(".part", ""))) new File(marks, id).delete();
    }

    // ---- the artwork itself

    private Art art(Item a) throws Exception {
        Art art = a instanceof Browser ? art(BitmapFactory.decodeStream(ctx.getAssets().open("web.jpg")))
                : a instanceof Mark ? art(new File(marks, a.key())) : art(a.key());
        if (art == null) throw new IOException("not a picture");
        return art;
    }

    /** A picture from the web, or null if it isn't one. */
    static Art art(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inScaled = false;
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 800) o.inSampleSize *= 2;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        return b == null ? null : art(b);
    }

    /** The shorter side of a picture in memory, or 0 if it isn't one. */
    static int narrowest(byte[] file) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(file, 0, file.length, o);
        return Math.max(0, Math.min(o.outWidth, o.outHeight));
    }

    private static Art art(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        b.recycle();
        return new Art(px, w, h);
    }

    private Art art(String pkg) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        ActivityInfo info = Store.door(pm, pkg).activityInfo;
        Resources r = pm.getResourcesForApplication(info.applicationInfo);
        int banner = info.banner != 0 ? info.banner : info.applicationInfo.banner;
        Bitmap b = banner == 0 ? null : raw(r, banner);
        if (b == null && banner != 0) b = drawn(info.loadBanner(pm), 640, 360);
        if (b == null && info.getIconResource() != 0) b = raw(r, info.getIconResource());
        return art(b != null ? b : drawn(info.loadIcon(pm), 320, 320));
    }

    /**
     * The largest version of a picture in the app, read straight from its file. Loading it the usual
     * way first blows it up to the screen's density, which for some apps takes 30 MB.
     */
    private static Bitmap raw(Resources r, int id) {
        String best = null;
        int cookie = 0, widest = 0;
        for (int density : new int[]{320, 480, 640}) {
            try {
                TypedValue v = new TypedValue();
                r.getValueForDensity(id, density, v, true);
                String file = String.valueOf(v.string);
                if (file.equals(best) || file.endsWith(".xml")) continue;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                decode(r, v.assetCookie, file, o);
                if (o.outWidth > widest) {
                    best = file;
                    cookie = v.assetCookie;
                    widest = o.outWidth;
                }
            } catch (Exception e) {
                // this density doesn't have it
            }
        }
        if (best == null) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inScaled = false;
            o.inSampleSize = 1;
            while (widest / (o.inSampleSize * 2) >= 1280) o.inSampleSize *= 2;     // a cover shows it 1280 wide
            return decode(r, cookie, best, o);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decode(Resources r, int cookie, String file, BitmapFactory.Options o) throws IOException {
        InputStream in = r.getAssets().openNonAsset(cookie, file, AssetManager.ACCESS_STREAMING);
        try {
            return BitmapFactory.decodeStream(in, null, o);
        } finally {
            in.close();
        }
    }

    /** Anything that isn't a plain picture file, drawn at this size. */
    private static Bitmap drawn(Drawable d, int w, int h) {
        if (d == null) return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        if (dw > 0 && dh > 0) {
            float fit = Math.min(w / (float) dw, h / (float) dh);
            w = Math.max(1, Math.round(dw * fit));
            h = Math.max(1, Math.round(dh * fit));
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, w, h);
        d.draw(new Canvas(b));
        return b;
    }
}
