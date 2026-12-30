package dev.softhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONException;

/**
 * What Soft Home gets from the internet: movies by name, and the pictures, names and pages of bookmarks.
 * Its methods are called on the main thread, and answer there. One thread searches and another fetches,
 * one thing at a time, so no server gets more than two requests at once and nothing has to wait for a
 * slow website except another website.
 */
final class Web {
    /** What is looked up goes here. */
    interface Answers {
        void found(String words, List<Mark> list, String problem);

        /** A bookmark has got its picture, name or page. */
        void filled(Mark m);

        void redraw();
    }

    private static final int PAGE = 400000, PICTURE = 3000000;     // bytes at most
    private static final int TYPING = 450;                         // a pause this long means someone has typed enough to ask

    private final Answers to;
    private final File marks, posters;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler searches = thread("searches"), fetches = thread("fetches");
    private final Object thumbJobs = new Object();
    private final Map<String, Bitmap> thumbs = new LinkedHashMap<>(16, 0.75f, true);
    private final Set<String> asked = new HashSet<>();             // thumbs that are on their way, or failed
    private final Map<String, String[]> shows = new HashMap<>();   // where their posters are; only for the fetching thread
    private final Set<String> filling = new HashSet<>();           // bookmarks that are being looked up
    private volatile String newest = "";
    private volatile boolean ranked = true;                        // Wikipedia puts the best known first
    private final Map<String, Found> answers = new LinkedHashMap<>(16, 0.75f, true);
    private final ArrayDeque<Long> asks = new ArrayDeque<>();      // when we asked, for turn()

    Web(Context ctx, Answers to) {
        this.to = to;
        marks = marks(ctx);
        posters = new File(ctx.getCacheDir(), "posters");
    }

    private static Handler thread(String name) {
        HandlerThread t = new HandlerThread(name, android.os.Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        return new Handler(t.getLooper());
    }

    /** Where the pictures of bookmarks are kept, each under its bookmark's id. */
    static File marks(Context ctx) {
        return new File(ctx.getFilesDir(), "marks");
    }

    // ---- searching

    /** What Wikipedia said to one question. */
    private static final class Found {
        List<Mark> list = new ArrayList<>();
        boolean all;                 // there are no others
    }

    /**
     * Looks for movies with these words in their name. What earlier answers have is there at once. Wikipedia
     * is only asked if that isn't enough, and once the typing pauses.
     */
    void find(final String words) {
        newest = words;
        searches.removeCallbacksAndMessages(null);
        if (Wiki.search(words, true) == null) return;
        List<Mark> best = new ArrayList<>();
        for (int n = words.length(); n > 0; n--) {
            Found f = answers.get(words.substring(0, n));
            if (f == null) continue;
            List<Mark> fit = Wiki.pick(f.list, words, n == words.length());
            if (fit.size() > best.size()) best = fit;
            if (n < words.length() && fit.size() < Wiki.SHOWN && (fit.isEmpty() || !f.all)) continue;
            show(words, best, "");
            return;
        }
        if (!best.isEmpty()) show(words, best, "");
        final List<Mark> have = best;
        searches.postDelayed(new Runnable() {
            private int tries;

            @Override
            public void run() {
                if (!words.equals(newest)) return;
                try {
                    turn();
                    Found f = new Found();
                    f.list = Wiki.found(Net.get(Wiki.search(words, ranked), PAGE).text());
                    f.all = f.list.size() < Wiki.MOST - 5;       // lists of films were left out
                    answer(words, f);
                } catch (Net.Busy e) {
                    Log.i("SoftHome", "search: " + e.getMessage());
                    if (++tries == 2 && have.isEmpty()) tell(words, have, "Wikipedia is busy. Still trying…");
                    searches.postDelayed(this, e.seconds * 1000L);
                } catch (Net.Refused e) {
                    Log.w("SoftHome", "search", e);
                    if (ranked) searches.post(this);             // it may not know this way to rank any more
                    else tell(words, have, "Wikipedia didn't answer, so only the name can be saved");
                    ranked = false;
                } catch (IOException | JSONException e) {
                    Log.w("SoftHome", "search", e);
                    tell(words, have, "Couldn't reach Wikipedia, so only the name can be saved");
                }
            }
        }, words.length() < 2 ? 3 * TYPING : TYPING);
    }

    /** Waits for our turn: Wikipedia and Wikidata together get at most eight questions a minute. */
    private synchronized void turn() throws Net.Busy {
        long now = SystemClock.elapsedRealtime();
        while (!asks.isEmpty() && asks.peekFirst() < now - 60000) asks.removeFirst();
        if (asks.size() >= 8) throw new Net.Busy((int) ((asks.peekFirst() + 61000 - now) / 1000));
        asks.addLast(now);
        Log.i("SoftHome", "question " + asks.size() + " in a minute");
    }

    private void answer(final String words, final Found f) {
        main.post(new Runnable() {
            @Override
            public void run() {
                answers.put(words, f);
                if (answers.size() > 30) answers.remove(answers.keySet().iterator().next());
                if (words.equals(newest)) show(words, Wiki.pick(f.list, words, true), "");
            }
        });
    }

    private void tell(final String words, final List<Mark> list, final String problem) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (words.equals(newest)) show(words, list, problem);
            }
        });
    }

    private void show(String words, List<Mark> list, String problem) {
        fetches.removeCallbacksAndMessages(thumbJobs);       // nobody needs the posters of the last answer now
        asked.clear();
        to.found(words, list, problem);
    }

    /** A movie's poster in the shape of its tile, or null while it loads. */
    Bitmap thumb(Mark m, final Palette p) {
        if (m.picture.isEmpty() && !Maze.show(m)) return null;
        final String name = m.label + "|" + m.about + "|" + p.dark;
        Bitmap have = thumbs.get(name);
        if (have != null || !asked.add(name)) return have;
        final Mark was = copy(m);
        fetches.postAtTime(new Runnable() {
            private int tries;

            @Override
            public void run() {
                try {
                    File f = poster(was, false);
                    Art art = f == null ? null : Pictures.art(f);
                    if (art == null) return;
                    final Bitmap b = Bitmap.createBitmap(art.poster(p.dark, p.panel, 20), Art.POSTER_W, Art.POSTER_H, Bitmap.Config.ARGB_8888);
                    b.setHasMipMap(true);                            // it is also drawn very small
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            thumbs.put(name, b);
                            if (thumbs.size() > 12) thumbs.remove(thumbs.keySet().iterator().next());
                            to.redraw();
                        }
                    });
                } catch (Net.Busy e) {
                    if (tries++ < 3) fetches.postAtTime(this, thumbJobs, SystemClock.uptimeMillis() + e.seconds * 1000L);
                } catch (IOException | JSONException | RuntimeException | OutOfMemoryError e) {
                    Log.w("SoftHome", "poster", e);
                }
            }
        }, thumbJobs, SystemClock.uptimeMillis());
        return null;
    }

    /** Another app is in front, so let go of what can be fetched again. */
    void rest() {
        thumbs.clear();
        asked.clear();
    }

    /** For another thread, because the bookmark itself belongs to the main one. */
    private static Mark copy(Mark m) {
        Mark c = new Mark();
        c.id = m.id;
        c.code = m.code;
        c.label = m.label;
        c.movie = m.movie;
        c.about = m.about;
        c.pkg = m.pkg;
        c.link = m.link;
        c.picture = m.picture;
        c.entry = m.entry;
        return c;
    }

    // ---- filling in bookmarks

    /** Looks up what a bookmark lacks: a movie's poster and its page in the app, or a website's name and icon. */
    void fill(final Mark m) {
        if (!filling.add(m.id)) return;
        final Mark was = copy(m), got = new Mark();
        fetches.post(new Runnable() {
            private int tries;

            @Override
            public void run() {
                boolean done = true;
                try {
                    if (was.movie) movie(was, got);
                    else website(was, got);
                } catch (Net.Busy e) {
                    if (tries++ < 3) {
                        fetches.postDelayed(this, e.seconds * 1000L);
                        return;
                    }
                    done = false;
                } catch (IOException | JSONException | RuntimeException | OutOfMemoryError e) {
                    Log.w("SoftHome", "looking up a bookmark", e);
                    done = false;                // there may be no connection; the next Home press tries again
                }
                final boolean all = done;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        filling.remove(m.id);
                        boolean same = m.pkg.equals(was.pkg);
                        if (same && !got.link.isEmpty()) m.link = got.link;
                        if (!got.label.isEmpty()) m.label = got.label;
                        m.code += got.code;
                        m.todo = !all;
                        to.filled(m);
                        if (!same) fill(m);      // another app was chosen in the meantime
                    }
                });
            }
        });
    }

    private void movie(Mark was, Mark got) throws IOException, JSONException {
        if (was.code + got.code == 0) {
            File f = poster(was, true);
            if (f != null) {
                copy(f, new File(marks, was.id));
                got.code = 1;
            }
        }
        if (!was.link.isEmpty() || was.entry.isEmpty()) return;
        for (String property : Links.properties(was.pkg)) {
            turn();
            got.link = Links.page(was.pkg, property, Wiki.value(Net.get(Wiki.claim(was.entry, property), PAGE).text()));
            if (!got.link.isEmpty()) return;
        }
    }

    private void website(Mark was, Mark got) throws IOException {
        String html = "", at = was.link;
        try {
            Net.Answer a = page(was.link, got);
            html = a.text();
            at = a.address;
        } catch (Net.Refused e) {
            Log.w("SoftHome", was.link + " " + e.getMessage());      // it doesn't talk to TVs, but its icon may still be there
        }
        got.label = Site.name(html, was.link);
        int tried = 0;
        for (String icon : Site.icons(html, at)) {
            if (++tried > 5) break;
            try {
                byte[] body = Net.get(icon, PICTURE).body;
                if (Pictures.narrowest(body) < 48) continue;         // too small to show on a TV
                write(body, new File(marks, was.id));
                got.code = 1;
                return;
            } catch (IOException e) {
                Log.i("SoftHome", icon + " " + e.getMessage());
            }
        }
    }

    /** The site's page. A few, such as those on a home network, can only be reached without encryption. */
    private static Net.Answer page(String link, Mark got) throws IOException {
        try {
            return Net.get(link, PAGE);
        } catch (Net.Refused | Net.Busy e) {
            throw e;
        } catch (IOException e) {
            if (!link.startsWith("https://")) throw e;
            String plain = "http://" + link.substring(8);
            Net.Answer a = Net.get(plain, PAGE);
            if (!a.address.startsWith("https://")) got.link = plain;
            return a;
        }
    }

    // ---- files

    /** The file of a movie's poster, or null if there is none. */
    private File poster(Mark m, boolean large) throws IOException, JSONException {
        if (Maze.show(m)) {
            String name = m.label + "|" + m.about;
            if (shows.size() > 200) shows.clear();
            if (!shows.containsKey(name)) shows.put(name, Maze.posters(Net.get(Maze.search(m.label), PAGE).text(), m));
            String[] at = shows.get(name);
            try {
                if (at != null) return file(at[large ? 1 : 0]);
            } catch (Net.Refused e) {
                return file(at[0]);              // it was too large
            }
        }
        return m.picture.isEmpty() ? null : file(m.picture);
    }

    /** A picture's file, fetched if it isn't there yet. */
    private File file(String from) throws IOException {
        File f = new File(posters, Integer.toHexString(from.hashCode()) + from.length());
        if (f.exists()) return f;
        byte[] body = Net.get(from, PICTURE).body;
        if (body.length >= PICTURE) throw new Net.Refused("with more than fits");
        write(body, f);
        File[] all = posters.listFiles();
        for (File old : all) if (all.length > 60 && old.lastModified() < System.currentTimeMillis() - 86400000L) old.delete();
        return f;
    }

    private static void copy(File from, File to) throws IOException {
        byte[] all = new byte[(int) from.length()];
        InputStream in = new FileInputStream(from);
        try {
            for (int at = 0, n; at < all.length && (n = in.read(all, at, all.length - at)) > 0; ) at += n;
        } finally {
            in.close();
        }
        write(all, to);
    }

    /** Writes the whole file or nothing. */
    private static void write(byte[] all, File to) throws IOException {
        to.getParentFile().mkdirs();
        File part = new File(to.getPath() + ".part");
        OutputStream out = new FileOutputStream(part);
        try {
            out.write(all);
        } finally {
            out.close();
        }
        if (!part.renameTo(to)) throw new IOException("couldn't keep " + to);
    }
}
