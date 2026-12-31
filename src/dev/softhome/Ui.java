package dev.softhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything Soft Home shows, and how the remote moves through it, on a 1920x1080 page. It knows
 * nothing about Android: it asks a Host for apps and pictures and draws with a Pen, so the same code
 * runs on the stick, in the preview and in the tests.
 */
final class Ui {
    static final int LEFT = 0, UP = 1, RIGHT = 2, DOWN = 3;
    static final int HOME = 0, MARKS = 1, LIVE = 2, SETTINGS = 3, SEARCH = 4;
    /** The steps inside Bookmarks: the bookmarks, finding a movie, typing an address, and choosing an app. */
    static final int LIST = 0, MOVIE = 1, SITE = 2, WHERE = 3;
    /** Where the focus is: the tabs at the top, an app's options, or the page itself. */
    static final int TABS = 0, OPTIONS = 1, CELLS = 2;
    /** Apps in the front row. The place after them is the web's. */
    static final int FRONT = 4;

    static final int TILE = 0, LINE = 1, KEY = 2, RESULT = 3;
    private static final int FIND = 1, STORE = 2, TV = 3, PLUS = 4, SECRET = 5, LETTER = 6;

    private static final float W = 1920, H = 1080, M = 96, RIGHT_EDGE = W - M;
    private static final float TILE_W = 320, TILE_H = 180, POSTER_W = 180, POSTER_H = 270, GAP = 32, ROUND = 18;
    private static final float ROW = 690, HIGH = 640; // the focused row of tiles sits here, and higher when it is posters
    private static final float TITLE = 404, META = 466, OPTION = 502, TITLE_W = 800;
    private static final float TEXT = 28, SMALL = 26;
    private static final String[] NAMES = {"Home", "Bookmarks", "Live TV", "Settings"};
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz0123456789", SECRETLY = "Private browsing in Chrome";

    /** Something the focus can land on. */
    static final class Cell {
        final int kind;
        final String key, label;
        final Item item;
        final App app;      // the item, if it is an app
        final Mark mark;    // the item, if it is a bookmark
        final float x, y, w, h;
        String detail = "";
        int glyph;
        float lit, speed;   // how focused it looks, and how fast that is changing
        float dx, dy;       // how far it still is from its place, after a change of order
        float seen;         // its picture fading in
        float shine = 1;    // the light crossing it, 1 when it has passed

        Cell(int kind, String key, String label, Item item, float x, float y, float w, float h) {
            this.kind = kind;
            this.key = key;
            this.label = label;
            this.item = item;
            app = item instanceof App ? (App) item : null;
            mark = item instanceof Mark ? (Mark) item : null;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        String id() {
            return item == null ? key : key + item.key();
        }
    }

    /** A full-screen background. The newest fades in over the ones before it. */
    private static final class Back {
        final Item item;
        final Object cover;   // null for bare colour, while pictures load
        final float from;     // the side it drifts in from
        float in, age;

        Back(Item item, Object cover, float from) {
            this.item = item;
            this.cover = cover;
            this.from = from;
        }
    }

    final Host host;
    Palette p;
    List<App> apps = new ArrayList<>();
    final List<Cell> cells = new ArrayList<>();
    List<Mark> marks = new ArrayList<>();
    final Item web = new Browser();
    int tab = HOME, step = LIST, zone = CELLS, sel, act;
    boolean showHidden;
    String query = "";
    String status = "";

    private List<App> front = new ArrayList<>();
    private List<Mark> found = new ArrayList<>();     // the movies Wikipedia knows by the name being typed
    private String problem = "";                      // why there are none
    private boolean asking;
    private Mark draft;                               // the movie that is about to get an app
    private boolean sure;                             // Remove has been pressed once
    private final List<String> heads = new ArrayList<>();
    private final List<Float> headY = new ArrayList<>();

    // everything that moves
    private long last;
    private float dt;
    private boolean busy, moving;
    private float scroll, target;
    private float enter = 1, leave;                   // rows rising in, and sinking as an app opens
    private Item opening;
    private final List<Back> backs = new ArrayList<>();
    private float rested;                             // time since the focus last moved
    private String title = "", oldTitle = "";
    private float titleIn = 1, side = 1;
    private float optionsIn, toastIn;
    private String toast = "";
    private float cx, cy, cw, ch, cursor;             // the highlight that slides between buttons
    private boolean touched;                          // a key was pressed since Home
    private final Map<String, float[]> fits = new HashMap<>();

    Ui(Host host, boolean dark) {
        this.host = host;
        p = new Palette(dark);
        layout(null);
    }

    // ---- what is on the page

    void setApps(List<App> list) {
        apps = list;
        rank();
        refresh();
    }

    void setMarks(List<Mark> list) {
        marks = list;
        refresh();
    }

    void refresh() {
        layout(id(current()));
    }

    /** The movies and shows with these words in their name, or what went wrong. Late answers are ignored. */
    void found(String words, List<Mark> list, String wrong) {
        if (tab != MARKS || step != MOVIE || !words.equals(query.trim())) return;
        asking = false;
        found = list;
        problem = wrong;
        refresh();
    }

    /** Fresh usage has arrived. Tiles only change places while nobody is steering. */
    void ranked() {
        if (touched || tab != HOME) return;
        rank();
        layout(null);
    }

    /** Picks the front row: the most used apps, topped up with the latest opened if there are too few. */
    private void rank() {
        List<App> shown = new ArrayList<>();
        for (App a : apps) if (!a.hidden) shown.add(a);
        front = new ArrayList<>(host.mostUsed(shown, FRONT));
        shown.removeAll(front);
        Collections.sort(shown, new Comparator<App>() {
            @Override
            public int compare(App a, App b) {
                if (a.opened != b.opened) return a.opened > b.opened ? -1 : 1;
                if (a.before != b.before) return a.before > b.before ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        while (front.size() < FRONT && !shown.isEmpty()) front.add(shown.remove(0));
    }

    /** The Home button: back to the front row, with fresh ranking. */
    void goHome() {
        zone = CELLS;
        touched = false;
        calm();
        rank();
        show(HOME, LIST);
    }

    /** Forgets messages and any app that was opening. */
    void calm() {
        status = "";
        opening = null;
        leave = 0;
        host.redraw();
    }

    /** The app Home starts on, or null. */
    App first() {
        return front.isEmpty() ? null : front.get(0);
    }

    /** The apps on Home in the order they are on it. */
    List<App> shown() {
        List<App> out = new ArrayList<>(front);
        for (App a : apps) if (!a.hidden && !front.contains(a)) out.add(a);
        return out;
    }

    /** Lets go of the backgrounds while something else is on the screen. */
    void rest() {
        backs.clear();
    }

    void say(String message) {
        calm();
        status = message;
    }

    private void show(int page, int to) {
        // what was typed is kept while choosing an app, in case of coming back
        boolean typed = to == WHERE || step == WHERE && to == MOVIE;
        tab = page;
        step = to;
        if (!typed) {
            query = "";
            found = new ArrayList<>();
            problem = "";
            asking = false;
        }
        sure = false;
        act = 0;
        sel = 0;
        scroll = 0;
        enter = 0;
        layout(null);
    }

    /** Puts the focus on this cell, if it is on the page. */
    private void focus(String id) {
        for (int i = 0; i < cells.size(); i++) if (cells.get(i).id().equals(id)) sel = i;
        reveal();
    }

    Cell current() {
        return sel >= 0 && sel < cells.size() ? cells.get(sel) : null;
    }

    private static String id(Cell c) {
        return c == null ? null : c.id();
    }

    private App app(String pkg) {
        for (App a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    private Cell add(int kind, String key, String label, Item item, float x, float y, float w, float h) {
        Cell c = new Cell(kind, key, label, item, x, y, w, h);
        cells.add(c);
        return c;
    }

    /**
     * A heading and its tiles, spread over the width of the page, and perhaps buttons after them: for each its
     * key, its name and what it does. y is the top of the first row. Returns where the next tiles would go.
     */
    private float tiles(String head, float y, List<? extends Item> list, float w, float h, int glyph, String... button) {
        heads.add(head);
        headY.add(y - 34);
        int n = (int) ((RIGHT_EDGE - M + GAP) / (w + GAP)), count = list.size() + button.length / 3;
        float gap = (RIGHT_EDGE - M - n * w) / (n - 1);
        for (int i = 0; i < count; i++) {
            float left = M + i % n * (w + gap), top = y + i / n * (h + GAP);
            if (i < list.size()) {
                add(TILE, "a:", list.get(i).label, list.get(i), left, top, w, h);
                continue;
            }
            int b = (i - list.size()) * 3;
            Cell c = add(TILE, button[b], button[b + 1], null, left, top, w, h);
            c.detail = button[b + 2];
            c.glyph = button[b].equals("web") ? FIND : glyph;
        }
        return y + (count + n - 1) / n * (h + GAP) + 66;
    }

    /** Puts everything in its place. keep is the cell to stay on, if it is still there. */
    private void layout(String keep) {
        Map<String, Cell> before = new HashMap<>();
        for (Cell c : cells) before.put(c.id(), c);
        cells.clear();
        heads.clear();
        headY.clear();
        if (tab == HOME) homePage();
        else if (tab == MARKS && step == LIST) marksPage();
        else if (tab == MARKS && step == MOVIE) moviePage();
        else if (tab == MARKS && step == SITE) sitePage();
        else if (tab == MARKS) wherePage();
        else if (tab == LIVE) livePage();
        else if (tab == SETTINGS) settingsPage();
        else searchPage();
        sel = Math.max(0, Math.min(sel, cells.size() - 1));
        for (int i = 0; i < cells.size(); i++) {
            Cell c = cells.get(i), was = before.get(c.id());
            if (c.id().equals(keep)) sel = i;
            if (was == null) continue;
            c.lit = was.lit;
            c.speed = was.speed;
            c.seen = was.seen;
            c.shine = was.shine;
            c.dx = was.x + was.dx - c.x;
            c.dy = was.y + was.dy - c.y;
        }
        if (zone == OPTIONS && options().length == 0) zone = CELLS;
        reveal();
    }

    private void homePage() {
        List<App> rest = new ArrayList<>();
        for (App a : apps) if ((!a.hidden || showHidden) && !front.contains(a)) rest.add(a);
        List<Item> first = new ArrayList<Item>(front);
        first.add(web);
        float y = 0;
        if (!front.isEmpty()) y = tiles("Most used", y, first, TILE_W, TILE_H, 0);
        if (!rest.isEmpty()) tiles(showHidden ? "More apps, hidden ones too" : "More apps", y, rest, TILE_W, TILE_H, 0);
    }

    private void marksPage() {
        List<Mark> movies = new ArrayList<>(), sites = new ArrayList<>();
        for (Mark m : marks) (m.movie ? movies : sites).add(m);
        float y = tiles("Movies and shows", 0, movies, POSTER_W, POSTER_H, PLUS, "movie", "Add a movie or show", "Find it by name, then choose the app you watch it in");
        tiles("Websites", y, sites, TILE_W, TILE_H, PLUS, "web", "Browse the web", "Search or type an address, without the ads",
                "site", "Add a website", "Type its address. It opens in Soft Home's browser");
    }

    private void moviePage() {
        keys("space", "delete", "clear");
        for (int i = 0; i < found.size() && i < Wiki.SHOWN; i++) row(i, "m:", found.get(i).label, found.get(i), 0).detail = found.get(i).about;
        if (query.trim().isEmpty()) return;
        row(Math.max(1, Math.min(found.size(), Wiki.SHOWN)), "typed", "Save “" + named(query) + "”", null, PLUS).detail = "Just the name, without a picture";
    }

    private void sitePage() {
        keys(".", "/", "-", ".com", "del", "clear");
        List<String> all = new ArrayList<>();
        String typed = Links.address(query);
        if (typed != null) all.add(typed);
        for (String g : Links.guesses(query)) if (all.size() < 5 && !all.contains("https://" + g)) all.add("https://" + g);
        int i = 0;
        for (String a : all) {
            String name = Links.name(Links.host(a));
            row(i++, "s:" + a, Links.shown(a), null, LETTER).detail = name.equals(Links.host(a)) ? "Save this website" : name;
        }
        for (Mark m : marks) if (m.secret()) return;
        row(i, "secret", "Incognito", null, SECRET).detail = SECRETLY;
    }

    /** The apps a movie can be watched in, for the one that is being saved. */
    private void wherePage() {
        List<App> all = new ArrayList<>();
        for (App a : shown()) if (Links.watchable(a)) all.add(a);
        tiles("Your apps", 0, all, TILE_W, TILE_H, 0);
    }

    /** A name typed in small letters, the way it would be written. */
    private static String named(String s) {
        StringBuilder out = new StringBuilder();
        for (String word : s.trim().split("\\s+")) {
            if (word.isEmpty()) continue;
            out.append(out.length() == 0 ? "" : " ").append(word.substring(0, 1).toUpperCase(Locale.US)).append(word.substring(1));
        }
        return out.toString();
    }

    private void livePage() {
        List<App> live = new ArrayList<>();
        for (App a : apps) if (a.live && !a.hidden) live.add(a);
        tiles("Live TV", 0, live, TILE_W, TILE_H, TV, "find", "Find live TV",
                live.isEmpty() ? "Hold OK on an app in Home to add it here" : "Look for live TV apps on Amazon's search page");
    }

    private void settingsPage() {
        String[][] lines = {
                {"sys", "Fire TV settings", "Network, sound, display, remotes and accounts"},
                {"dark", p.dark ? "Light mode" : "Dark mode", p.dark ? "Switch to the light look" : "Switch to the dark look"},
                {"hid", showHidden ? "Stop showing hidden apps" : "Show hidden apps", "They appear at the end of Home. Hold OK on one to bring it back"},
                {"store", "Appstore", "Find and update apps"},
                {"amz", "Amazon Home", "Open the original home screen. Press Home to come back"}};
        for (int i = 0; i < lines.length; i++) {
            add(LINE, lines[i][0], lines[i][1], null, M - 32, 220 + i * 140, 980, 120).detail = lines[i][2];
        }
    }

    /** The keyboard. What its last row has depends on what there is to type. */
    private void keys(String... last) {
        for (int i = 0; i < LETTERS.length(); i++) {
            String s = LETTERS.substring(i, i + 1);
            add(KEY, "k" + s, s, null, M - 14 + i % 6 * 96, 376 + i / 6 * 86, 80, 72);
        }
        float w = 576f / last.length;
        for (int i = 0; i < last.length; i++) add(KEY, "k" + last[i], last[i], null, M - 14 + i * w, 376 + 6 * 86, w - 16, 72);
    }

    private void searchPage() {
        keys("space", "delete", "clear");
        String q = query.trim().toLowerCase(Locale.US);
        if (q.isEmpty()) return;
        List<App> found = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {        // names that start with it, then names that contain it
            for (App a : apps) {
                if (a.hidden && !showHidden) continue;
                String name = a.label.toLowerCase(Locale.US);
                if (found.size() < 4 && name.startsWith(q) == (pass == 0) && name.contains(q)) found.add(a);
            }
        }
        int row = 0;
        for (App a : found) row(row++, "s:", a.label, a, 0);
        for (App a : apps) if (a.searchable && !a.hidden && row < 6) row(row++, "i:", "Search in " + a.label, a, FIND);
        row(row, "store", "Open Amazon's search page", null, STORE);
    }

    /** A line beside the keyboard. */
    private Cell row(int i, String key, String label, Item item, int glyph) {
        Cell c = add(RESULT, key, label, item, 820, 376 + i * 86, RIGHT_EDGE + 14 - 820, 78);
        c.glyph = glyph;
        return c;
    }

    /** Pages made of tiles scroll, and show what is focused behind them. */
    private boolean scrolls() {
        return tab == HOME || tab == LIVE || tab == MARKS && (step == LIST || step == WHERE);
    }

    /** True while there is a line to type in. */
    boolean typing() {
        return tab == SEARCH || tab == MARKS && (step == MOVIE || step == SITE);
    }

    /** Where the focused row of tiles sits. */
    private float line() {
        return tab == MARKS && step == LIST ? HIGH : ROW;
    }

    private void reveal() {
        Cell c = current();
        target = c == null || !scrolls() || zone == TABS ? 0 : c.y;
        rested = 0;
        host.redraw();
    }

    String[] options() {
        Cell c = current();
        if (!scrolls() || c == null || c.app == null && c.mark == null || step == WHERE) return new String[0];
        if (c.mark != null) {
            String remove = sure ? "Press again to remove" : "Remove";
            if (c.mark.movie) return new String[]{"Open", "Change app", remove};
            List<String> all = new ArrayList<>();
            all.add("Open");
            if (!c.mark.secret() && app(Links.CHROME) != null) all.add("Open in Chrome");
            if (!c.mark.secret() && app(Links.SILK) != null) all.add("Open in Silk");
            all.add(remove);
            return all.toArray(new String[0]);
        }
        return new String[]{"Open", c.app.live ? "Remove from Live TV" : "Add to Live TV", c.app.hidden ? "Unhide" : "Hide", "App info"};
    }

    // ---- the remote

    void move(int way) {
        touched = true;
        sure = false;
        side = way == LEFT ? -1 : 1;
        if (zone == TABS) {
            int to = tab + (way == RIGHT ? 1 : way == LEFT ? -1 : 0);
            if (way == DOWN && !cells.isEmpty()) zone = CELLS;
            else if (to != tab && to >= HOME && to <= SEARCH) show(to, LIST);
        } else if (zone == OPTIONS) {
            if (way == LEFT) act = Math.max(0, act - 1);
            if (way == RIGHT) act = Math.min(options().length - 1, act + 1);
            if (way == UP) zone = TABS;
            if (way == DOWN) zone = CELLS;
        } else {
            Cell to = next(way);
            if (to != null) {
                sel = cells.indexOf(to);
                to.shine = -0.25f;
            } else if (way == UP) {
                zone = TABS;
            }
        }
        reveal();
    }

    /** The nearest cell that way, or null. Up and down stay on their side of the search page. */
    private Cell next(int way) {
        Cell from = current(), best = null;
        if (from == null) return null;
        float close = Float.MAX_VALUE, midX = from.x + from.w / 2, midY = from.y + from.h / 2;
        for (Cell c : cells) {
            if (c == from) continue;
            boolean across = (c.kind == RESULT) != (from.kind == RESULT);
            float far;
            if (way == LEFT || way == RIGHT) {
                float gap = way == LEFT ? from.x - c.x - c.w : c.x - from.x - from.w;
                boolean level = c.y < from.y + from.h && from.y < c.y + c.h;
                if (gap < 0 || !level && !across) continue;
                far = gap + Math.abs(c.y + c.h / 2 - midY) * (level ? 0.1f : 3);
            } else {
                float gap = way == UP ? from.y - c.y - c.h : c.y - from.y - from.h;
                if (gap < 0 || across) continue;
                far = gap * 100 + Math.abs(c.x + c.w / 2 - midX);
            }
            if (far < close) {
                close = far;
                best = c;
            }
        }
        return best;
    }

    void ok() {
        touched = true;
        Cell c = current();
        if (zone == TABS) {
            move(DOWN);
        } else if (c == null) {
            return;
        } else if (zone == OPTIONS) {
            choose(c, act);
        } else if (tab == MARKS && step == WHERE) {
            watchIn(c.app);
        } else if (c.kind == RESULT && c.mark != null) {
            place(c.mark);
        } else if (c.key.equals("i:")) {
            host.searchIn(c.app, query.trim());
        } else if (c.item != null) {
            launch(c.item, "");
        } else if (c.kind == KEY) {
            if (c.key.equals("kspace")) type(" ");
            else if (c.key.startsWith("kdel")) erase();
            else if (c.key.equals("kclear")) clear();
            else type(c.label);
        } else if (c.key.equals("movie")) {
            show(MARKS, MOVIE);
        } else if (c.key.equals("web")) {
            host.web();
        } else if (c.key.equals("site")) {
            show(MARKS, SITE);
        } else if (c.key.equals("typed")) {
            Mark m = new Mark();
            m.movie = true;
            m.label = named(query);
            place(m);
        } else if (c.key.startsWith("s:")) {
            save(site(c.key.substring(2)));
        } else if (c.key.equals("secret")) {
            save(Mark.incognito());
        } else if (c.key.equals("sys")) {
            host.settings();
        } else if (c.key.equals("amz")) {
            host.amazonHome();
        } else if (c.key.equals("store")) {
            host.searchStore(tab == SEARCH ? query.trim() : "");
        } else if (c.key.equals("find")) {
            host.searchStore("live tv");
        } else if (c.key.equals("hid")) {
            showHidden = !showHidden;
            refresh();
        } else if (c.key.equals("dark")) {
            p = new Palette(!p.dark);
            backs.clear();
            host.setDark(p.dark);
            refresh();
        }
    }

    private void choose(Cell c, int option) {
        App a = c.app;
        if (option == 0) {
            launch(c.item, "");
        } else if (c.mark != null) {
            choose(c.mark, option);
        } else if (option == 1) {
            a.live = !a.live;
            host.setLive(a, a.live);
            refresh();
        } else if (option == 2) {
            a.hidden = !a.hidden;
            host.setHidden(a, a.hidden);
            zone = CELLS;
            rank();
            refresh();
        } else {
            host.info(a);
        }
    }

    private void choose(Mark m, int option) {
        if (option < options().length - 1) {
            if (m.movie) place(m);
            else launch(m, options()[option].endsWith("Silk") ? Links.SILK : Links.CHROME);
        } else if (!sure) {
            sure = true;
            host.redraw();
        } else {
            sure = false;
            zone = CELLS;
            marks.remove(m);
            host.keep(marks);
            refresh();
        }
    }

    private void launch(Item i, String browser) {
        say("");
        opening = i;
        if (i instanceof App) host.open((App) i);
        else if (i instanceof Mark) host.open((Mark) i, browser);
        else host.web();
    }

    // ---- bookmarks

    /** Asks which app this movie is watched in. */
    private void place(Mark m) {
        draft = m;
        show(MARKS, WHERE);
        focus("a:" + m.pkg);
    }

    private void watchIn(App a) {
        Mark m = draft;
        for (Mark o : marks) if (!m.entry.isEmpty() && o.entry.equals(m.entry)) m = o;      // it is there already
        if (!m.pkg.equals(a.pkg)) m.link = "";                                              // that was its page in another app
        m.pkg = a.pkg;
        save(m);
    }

    /** Another app shares this page, so it is saved without anything else changing on the screen. */
    void share(String address) {
        keep(site(address));
        refresh();
    }

    /** The bookmark for this address, or a new one. */
    private Mark site(String address) {
        for (Mark m : marks) if (!m.movie && m.link.equals(address)) return m;
        Mark m = new Mark();
        m.link = address;
        m.label = Links.name(Links.host(address));
        return m;
    }

    /** Saves a bookmark and shows it. */
    private void save(Mark m) {
        keep(m);
        show(MARKS, LIST);
        focus("a:" + m.id);
    }

    /** Adds a bookmark, unless it is there already. The host looks up what it lacks. */
    private void keep(Mark m) {
        if (!marks.contains(m)) {
            if (!m.secret()) m.id = free();
            marks.add(m);
        }
        m.todo = !m.secret();
        host.keep(marks);
    }

    /** A name for a new bookmark that no other one has. */
    private String free() {
        for (long n = host.now(); ; n++) {
            boolean taken = false;
            for (Mark m : marks) taken |= m.id.equals("mark" + n);
            if (!taken) return "mark" + n;
        }
    }

    // ---- typing

    void type(String s) {
        if (!typing() || query.length() >= 60 || tab == MARKS && step == SITE && s.equals(" ")) return;
        zone = CELLS;
        query += tab == MARKS && step == SITE ? s : s.toLowerCase(Locale.US);
        typed();
    }

    void erase() {
        if (!typing() || query.isEmpty()) return;
        query = query.substring(0, query.length() - 1);
        typed();
    }

    private void clear() {
        query = "";
        typed();
    }

    private void typed() {
        if (tab == MARKS && step == MOVIE) {
            String words = query.trim();
            asking = !words.isEmpty();
            problem = "";
            found = new ArrayList<>();
            host.findMovies(words);              // may answer at once, and again later
        }
        refresh();
    }

    /** OK held down, or the menu button. */
    void hold() {
        touched = true;
        if (zone != CELLS || options().length == 0) return;
        zone = OPTIONS;
        act = options().length > 2 ? 1 : 0;      // never straight on Remove
        reveal();
    }

    void back() {
        touched = true;
        sure = false;
        if (zone == OPTIONS) {
            zone = CELLS;
        } else if (tab == MARKS && step == WHERE && !marks.contains(draft)) {
            show(MARKS, MOVIE);
            focus("m:" + draft.id);
        } else if (tab == MARKS && step != LIST) {
            String from = step == WHERE ? "a:" + draft.id : step == MOVIE ? "movie" : "site";
            zone = CELLS;
            show(MARKS, LIST);
            focus(from);
        } else if (tab == HOME) {
            zone = CELLS;
            sel = 0;
        } else if (zone == CELLS) {
            zone = TABS;
        } else {
            zone = CELLS;
            show(HOME, LIST);
        }
        reveal();
    }

    // ---- movement

    /** Moves everything on to time t, in milliseconds. True while something is still moving. */
    boolean step(long t) {
        dt = moving ? Math.max(0, Math.min(50, t - last)) : 16;
        last = t;
        busy = false;
        rested += dt;
        scroll = go(scroll, target, 85, 0.4f);
        enter = run(enter, 420);
        leave = opening == null ? 0 : run(leave, 320);
        optionsIn = go(optionsIn, zone == OPTIONS ? 1 : 0, 65, 0.01f);
        if (!status.isEmpty()) toast = status;
        toastIn = go(toastIn, status.isEmpty() ? 0 : 1, 80, 0.01f);
        titles();
        covers();
        slide();
        Cell now = current();
        for (Cell c : cells) {
            boolean lit = c == now && zone != TABS;
            spring(c, lit ? 1 : 0);
            c.dx = go(c.dx, 0, 110, 0.4f);
            c.dy = go(c.dy, 0, 110, 0.4f);
            if (c.seen < 1 && picture(c) != null) c.seen = run(c.seen, 220);
            if (c.kind == TILE && c.shine < 1) c.shine = run(c.shine, 800);
        }
        return moving = busy;
    }

    /** Eases towards a value: most of the way in the first few frames, then settling. */
    private float go(float v, float to, float slow, float near) {
        if (Math.abs(to - v) < near) return to;
        busy = true;
        return to + (v - to) * (float) Math.exp(-dt / slow);
    }

    /** Runs steadily up to 1 in this many milliseconds. */
    private float run(float v, float time) {
        if (v >= 1) return 1;
        busy = true;
        return Math.min(1, v + dt / time);
    }

    /** A springy version of go for the focused tile. It overshoots by a hair, which makes it feel alive. */
    private void spring(Cell c, float to) {
        if (Math.abs(to - c.lit) < 0.004f && Math.abs(c.speed) < 0.05f) {
            c.lit = to;
            c.speed = 0;
            return;
        }
        busy = true;
        for (float left = dt / 1000; left > 0; left -= 0.004f) {
            float s = Math.min(left, 0.004f);
            c.speed += ((to - c.lit) * 520 - c.speed * 28) * s;
            c.lit += c.speed * s;
        }
    }

    private void titles() {
        Cell c = current();
        String now = !scrolls() || c == null ? "" : step == WHERE ? draft.label : c.label;
        if (!now.equals(title)) {
            oldTitle = title;
            title = now;
            titleIn = 0;
        }
        titleIn = run(titleIn, 320);
    }

    /** What the background is about. While choosing an app for a movie, that is nothing: the movie comes first. */
    private Item wanted() {
        Cell c = current();
        return scrolls() && c != null && step != WHERE ? c.item : null;
    }

    private Object picture(Cell c) {
        return c.item == null ? null : c.kind == RESULT && c.mark != null ? host.thumb(c.mark) : host.tile(c.item);
    }

    /** Brings in the focused item's cover once the focus rests, and drops the ones it has covered up. */
    private void covers() {
        Item a = wanted();
        Object cover = a != null ? host.cover(a) : host.page(front.isEmpty() ? Art.NEUTRAL : front.get(0).accent);
        Back top = backs.isEmpty() ? null : backs.get(backs.size() - 1);
        boolean stale = top == null || top.item != a || cover != null && !cover.equals(top.cover);     // a bookmark's picture can come later
        if (stale) {
            // while a cover loads the last one stays, but not for long
            boolean ready = top == null || rested > (cover != null ? 60 : 300);
            boolean waiting = top != null && top.item == a && cover == null;
            if (ready && !waiting) backs.add(new Back(a, cover, side));
            else if (!waiting) busy = true;
            if (top == null) backs.get(0).in = backs.get(0).age = 1;
        }
        int solid = 0;
        for (int i = 0; i < backs.size(); i++) {
            Back b = backs.get(i);
            b.in = run(b.in, 380);
            b.age = run(b.age, 1000);
            if (b.in >= 1) solid = i;
        }
        solid = Math.max(solid, backs.size() - 3);    // never pile up more than three
        if (solid > 0) backs.subList(0, solid).clear();
    }

    /** Moves the highlight to the focused button. It appears in place, then slides from there on. */
    private void slide() {
        float[] to = spot();
        if (to == null) {
            cursor = go(cursor, 0, 55, 0.01f);
            return;
        }
        if (cursor < 0.02f) {
            cx = to[0];
            cy = to[1];
            cw = to[2];
            ch = to[3];
        }
        cursor = go(cursor, 1, 55, 0.01f);
        cx = go(cx, to[0], 50, 0.4f);
        cy = go(cy, to[1], 50, 0.4f);
        cw = go(cw, to[2], 50, 0.4f);
        ch = go(ch, to[3], 50, 0.4f);
    }

    /** The focused button's box, or null when a tile has the focus. */
    private float[] spot() {
        if (zone == TABS) return tabBox(tab);
        if (zone == OPTIONS) return optionBox(act);
        Cell c = current();
        return c == null || c.kind == TILE ? null : new float[]{c.x, c.y, c.w, c.h};
    }

    private float[] tabBox(int i) {
        if (i == SEARCH) return new float[]{searchX() - 30, 52, 60, 60};
        float x = M;
        for (int k = 0; k < i; k++) x += host.measure(NAMES[k], TEXT, Pen.REGULAR) + 56;
        return new float[]{x - 26, 52, host.measure(NAMES[i], TEXT, Pen.REGULAR) + 52, 60};
    }

    /** The middle of the search button, to the left of the date. */
    private float searchX() {
        return RIGHT_EDGE - host.measure(host.clock(), TEXT, Pen.REGULAR) - 28 - host.measure(host.date(), TEXT, Pen.LIGHT) - 58;
    }

    private float[] optionBox(int i) {
        String[] all = options();
        float x = M - 4;
        for (int k = 0; k < i && k < all.length; k++) x += host.measure(all[k], SMALL, Pen.REGULAR) + 52 + 14;
        return new float[]{x, OPTION, (i < all.length ? host.measure(all[i], SMALL, Pen.REGULAR) : 0) + 52, 60};
    }

    // ---- drawing

    void draw(Pen pen) {
        pen.clear(p.base);
        for (Back b : backs) background(pen, b);
        if (scrolls()) {
            rows(pen);
            if (step == WHERE) poster(pen);
            hero(pen);
        } else if (tab == SETTINGS) {
            settings(pen);
        } else {
            search(pen);
        }
        header(pen);
        if (toastIn > 0) {
            float w = host.measure(toast, TEXT, Pen.REGULAR) + 72, y = 968 + 40 * (1 - toastIn);
            pen.box((W - w) / 2, y, w, 68, 34, Palette.alpha(p.on, toastIn));
            pen.text(toast, W / 2, y + 44, TEXT, Palette.alpha(p.base, toastIn), Pen.REGULAR, Pen.CENTER);
        }
    }

    private void background(Pen pen, Back b) {
        float show = Art.smooth(b.in), away = 1 - out(b.age);
        if (b.cover == null) {
            pen.box(0, 0, W, H, 0, Palette.alpha(p.base, show));
            return;
        }
        float grow = 0.04f * away, shift = 30 * away * b.from;
        pen.image(b.cover, shift - W * grow / 2, -H * grow / 2, W * (1 + grow), H * (1 + grow), show);
        // a website without an icon shows its symbol where the art would be
        if (bare(b.item)) symbol(pen, (Mark) b.item, 1280 + shift, 356, 4.4f * (1 + grow), Palette.alpha(p.on, 0.9f * show));
    }

    private void hero(Pen pen) {
        Cell c = current();
        if (c == null) {
            pen.text("No apps yet", M - 4, TITLE, 96, p.on, Pen.DISPLAY, Pen.LEFT);
            return;
        }
        float in = out(titleIn), gone = 1 - Math.min(1, titleIn * 2.6f);
        if (gone > 0 && !oldTitle.isEmpty()) name(pen, oldTitle, -26 * side * (1 - gone), gone);
        name(pen, title, 44 * side * (1 - in), Math.min(1, titleIn * 1.6f));

        float quiet = 1 - optionsIn;
        pen.text(fit(meta(c), TEXT, Pen.LIGHT, TITLE_W), M, META, TEXT, Palette.alpha(p.body, in), Pen.LIGHT, Pen.LEFT);
        if (c.app == null && c.mark == null || opening != null) return;
        if (quiet > 0) {
            String hint = step == WHERE ? way(c.app) : "Hold OK for options";
            pen.text(hint, M, META + 46, 24, Palette.alpha(p.rest, 0.85f * quiet * in), Pen.LIGHT, Pen.LEFT);
        }
        if (optionsIn <= 0) return;
        String[] all = options();
        for (int i = 0; i < all.length; i++) {
            float[] b = optionBox(i);
            pen.box(b[0], b[1] + 16 * quiet, b[2], b[3], 30, Palette.alpha(p.on, 0.11f * optionsIn));
        }
        if (zone == OPTIONS) highlight(pen, 16 * quiet);
        for (int i = 0; i < all.length; i++) {
            float[] b = optionBox(i);
            pen.text(all[i], b[0] + b[2] / 2, b[1] + 39 + 16 * quiet, SMALL, Palette.alpha(ink(p.on, b), optionsIn), Pen.REGULAR, Pen.CENTER);
        }
    }

    /** The poster of the movie that is getting an app. */
    private void poster(Pen pen) {
        Object picture = host.thumb(draft);
        if (picture == null) return;
        float show = Math.min(1, enter * 1.5f), x = RIGHT_EDGE - 224, y = 184 + 30 * (1 - out(enter));
        pen.glow(x, y, 224, 336, Art.NEUTRAL, 0.4f * show);
        pen.image(picture, x, y, 224, 336, show);
    }

    /** The name, as large as fits beside the art. A long one gets two lines rather than small letters. */
    private void name(Pen pen, String s, float shift, float alpha) {
        if (s.isEmpty()) return;
        float[] fit = fits.get(s);
        if (fit == null) {
            if (fits.size() > 60) fits.clear();
            fits.put(s, fit = lines(s));
        }
        int split = (int) fit[1], color = Palette.alpha(p.on, alpha);
        if (split > 0) pen.text(fit(s.substring(0, split), fit[0], Pen.DISPLAY, TITLE_W), M - 4 + shift, TITLE - fit[0] * 1.12f, fit[0], color, Pen.DISPLAY, Pen.LEFT);
        pen.text(fit(s.substring(split).trim(), fit[0], Pen.DISPLAY, TITLE_W), M - 4 + shift, TITLE, fit[0], color, Pen.DISPLAY, Pen.LEFT);
    }

    /** The size a name is written in, and where its second line begins, 0 if it has only one. */
    private float[] lines(String s) {
        float one = size(s, 108), two = 0, widest = 0;
        int split = 0;
        for (int i = s.indexOf(' '); one < 64 && i > 0; i = s.indexOf(' ', i + 1)) {
            String first = s.substring(0, i), second = s.substring(i + 1);
            float both = Math.min(size(first, 72), size(second, 72));
            float wide = Math.max(host.measure(first, both, Pen.DISPLAY), host.measure(second, both, Pen.DISPLAY));
            if (both < two || both == two && wide >= widest) continue;      // of equally large ones, the most even
            two = both;
            widest = wide;
            split = i;
        }
        return split > 0 ? new float[]{two, split} : new float[]{one, 0};
    }

    /** The largest size up to this one at which the text fits. Letters have rounded widths, so scaling alone is not exact. */
    private float size(String s, float size) {
        float wide = host.measure(s, size, Pen.DISPLAY);
        if (wide > TITLE_W) size *= TITLE_W / wide;
        while (size > 50 && host.measure(s, size, Pen.DISPLAY) > TITLE_W) size--;
        return Math.max(50, size);
    }

    private String meta(Cell c) {
        if (step == WHERE) return "Where do you watch it?";
        if (c.item == null) return c.detail;
        if (opening != null) return "Opening…";
        if (c.mark != null) return about(c.mark);
        if (c.app == null) return "Steer a cursor with the arrows. Blocks most ads";
        if (zone == OPTIONS) {
            String version = c.app.version.isEmpty() ? "" : "Version " + c.app.version;
            return version + (version.isEmpty() || c.app.about.isEmpty() ? "" : ". ") + c.app.about;
        }
        String s = last(c.app, host.now());
        return c.app.hidden ? s + ". Hidden" : s;
    }

    private String about(Mark m) {
        if (m.secret()) return SECRETLY;
        if (!m.movie) return Links.shown(m.link);
        App a = app(m.pkg);
        if (a == null) return "The app for this has been removed. Hold OK to choose another";
        String where = (Links.how(a, m) == Links.SEARCH ? "Searches " : Links.how(a, m) == Links.PAGE ? "Opens in " : "Opens ") + a.label;
        return m.about.isEmpty() ? where : where + ". " + m.about;
    }

    /** What this app will do with the movie being saved. */
    private String way(App a) {
        boolean page = !draft.entry.isEmpty() && !Links.properties(a.pkg).isEmpty(), search = a.searchable;
        if (page) return "Opens its page there, " + (search ? "or searches for it" : "if there is one");
        return search ? "Searches for it there" : a.label + " just opens. It can't be told what to show";
    }

    private void rows(Pen pen) {
        float rise = 90 * (1 - out(enter)) + 46 * Art.smooth(leave);
        float show = Math.min(1, enter * 1.5f) * (1 - 0.88f * Art.smooth(leave));
        for (int i = 0; i < heads.size(); i++) {
            float y = line() + headY.get(i) - scroll;
            if (y > H + 40) continue;
            pen.text(heads.get(i), M, y + rise, TEXT, Palette.alpha(p.body, show * under(y + 34) * 0.9f), Pen.REGULAR, Pen.LEFT);
        }
        Cell now = current();
        for (Cell c : cells) if (c != now) tile(pen, c, rise, show);
        if (now != null) tile(pen, now, rise, show);      // last, so its light falls on its neighbours
    }

    /** Rows that have scrolled up behind the name fade away. */
    private float under(float y) {
        return y >= line() - 4 ? 1 : Math.max(0, 1 - (line() - 4 - y) / 110);
    }

    private void tile(Pen pen, Cell c, float rise, float show) {
        float top = line() + c.y + c.dy - scroll;
        show *= under(top);
        if (top + rise > H + 60 || show <= 0.01f) return;
        float lit = Math.max(0, Math.min(1, c.lit)), grow = 1 + 0.1f * c.lit;
        float w = c.w * grow, h = c.h * grow;
        float x = c.x + c.dx - (w - c.w) / 2, y = top + rise - (h - c.h) / 2;
        if (lit > 0.01f) pen.glow(x, y, w, h, c.item == null ? Art.NEUTRAL : c.item.accent, lit * show * (p.dark ? 0.85f : 0.7f));
        float rest = c.app != null && c.app.hidden ? 0.3f : p.dark ? 0.82f : 0.94f;
        float bright = (rest + (1 - rest) * lit) * show;
        boolean site = c.mark != null && !c.mark.movie;
        Object picture = picture(c);
        if (picture == null || c.seen < 1) {
            pen.box(x, y, w, h, ROUND * grow, Palette.alpha(p.panel, bright));
            if (c.item == null) glyph(pen, c.glyph, x + w / 2, y + h / 2, Palette.alpha(p.on, bright), 0.8f * grow, 3.5f);
            else if (site) symbol(pen, c.mark, x + w / 2, y + h * 0.41f, grow, Palette.alpha(p.on, bright));
            else if (c.item != web) words(pen, c.label, x + w / 2, y + h / 2, w - 36, grow, Palette.alpha(p.body, bright));
        }
        if (picture != null) pen.image(picture, x, y, w, h, bright * c.seen);
        if (site || c.item == web) {
            int ink = site || picture == null ? p.body : 0xFFFFFFFF;       // the browser's picture is dark on every page
            pen.text(fit(c.label, 23 * grow, Pen.REGULAR, w - 40), x + w / 2, y + h * 0.87f, 23 * grow, Palette.alpha(ink, bright), Pen.REGULAR, Pen.CENTER);
        }
        if (c.shine > 0 && c.shine < 1 && lit > 0) pen.shine(x, y, w, h, ROUND * grow, c.shine);
        if (lit > 0.01f) {
            pen.frame(x - 5.5f, y - 5.5f, w + 11, h + 11, ROUND * grow + 5.5f, 3, Palette.alpha(p.on, lit * show * 0.95f));
        }
    }

    /** A name on a tile without a picture, on as many lines as it needs. */
    private void words(Pen pen, String s, float x, float y, float width, float grow, int color) {
        float size = 26 * grow;
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : s.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && host.measure(longer, size, Pen.REGULAR) > width) {
                lines.add(line);
                longer = word;
            }
            line = longer;
        }
        lines.add(line);
        while (lines.size() > 5) lines.remove(5);
        float at = y - (lines.size() - 1) * size * 0.64f + size * 0.36f;
        for (String l : lines) {
            pen.text(fit(l, size, Pen.REGULAR, width), x, at, size, color, Pen.REGULAR, Pen.CENTER);
            at += size * 1.28f;
        }
    }

    /** True for a bookmark that is shown by a symbol, because it has no picture of its own. */
    private static boolean bare(Item i) {
        return i instanceof Mark && !((Mark) i).movie && i.code == 0;
    }

    /** What stands for a website without an icon: its first letter, or a hat and glasses for private browsing. */
    private void symbol(Pen pen, Mark m, float x, float y, float size, int color) {
        if (m.secret()) glyph(pen, SECRET, x, y, color, size, 4 * size);
        else pen.text(m.label.substring(0, 1).toUpperCase(Locale.US), x, y + 32 * size, 88 * size, color, Pen.DISPLAY, Pen.CENTER);
    }

    private void header(Pen pen) {
        if (zone == TABS) highlight(pen, 0);
        for (int i = 0; i < NAMES.length; i++) {
            float[] b = tabBox(i);
            pen.text(NAMES[i], b[0] + 26, 92, TEXT, ink(tab == i ? p.on : p.rest, b), Pen.REGULAR, Pen.LEFT);
        }
        String clock = host.clock();
        pen.text(clock, RIGHT_EDGE, 92, TEXT, p.on, Pen.REGULAR, Pen.RIGHT);
        pen.text(host.date(), RIGHT_EDGE - host.measure(clock, TEXT, Pen.REGULAR) - 28, 92, TEXT, p.body, Pen.LIGHT, Pen.RIGHT);
        glyph(pen, FIND, searchX(), 82, ink(tab == SEARCH ? p.on : p.body, tabBox(SEARCH)), 0.36f, 2.6f);
    }

    private void settings(Pen pen) {
        float show = Math.min(1, enter * 1.5f), rise = 60 * (1 - out(enter));
        for (Cell c : cells) pen.box(c.x, c.y + rise, c.w, c.h, 26, Palette.alpha(p.on, 0.055f * show));
        if (zone == CELLS) highlight(pen, rise);
        for (Cell c : cells) {
            float[] b = {c.x, c.y, c.w, c.h};
            pen.text(c.label, c.x + 32, c.y + 54 + rise, 36, Palette.alpha(ink(p.on, b), show), Pen.REGULAR, Pen.LEFT);
            pen.text(c.detail, c.x + 32, c.y + 94 + rise, 24, Palette.alpha(ink(p.rest, b), show), Pen.LIGHT, Pen.LEFT);
        }
    }

    private void search(Pen pen) {
        float show = Math.min(1, enter * 1.5f), rise = 60 * (1 - out(enter));
        boolean none = query.isEmpty();
        String s = none ? tab == SEARCH ? "Search" : step == MOVIE ? "Add a movie or show" : "Add a website" : query;
        while (host.measure(s, 84, Pen.DISPLAY) > W - 2 * M - 20) s = s.substring(1);
        pen.text(s, M - 3, 262, 84, Palette.alpha(none ? p.rest : p.on, show), Pen.DISPLAY, Pen.LEFT);
        if (!none) pen.box(M + 6 + host.measure(s, 84, Pen.DISPLAY), 192, 4, 84, 2, Palette.alpha(p.on, show));
        if (none) {
            String hint = tab == SEARCH ? "Your apps, and apps that can be searched" : step == MOVIE ? "Type part of its name. Details come from Wikipedia and TVmaze" : "Type its address, such as espn.com";
            pen.text(hint, M, 322, TEXT, Palette.alpha(p.rest, show), Pen.LIGHT, Pen.LEFT);
        } else if (tab == MARKS && (step == MOVIE ? found.isEmpty() : Links.address(query) == null)) {
            String why = step == SITE ? "That isn't an address yet" : asking ? "Looking…" : problem.isEmpty() ? "No movie or show by that name" : problem;
            pen.text(why, 966, 424 + rise, TEXT, Palette.alpha(p.rest, show), Pen.LIGHT, Pen.LEFT);
        }
        for (Cell c : cells) pen.box(c.x, c.y + rise, c.w, c.h, 20, Palette.alpha(p.on, 0.055f * show));
        if (zone == CELLS) highlight(pen, rise);
        for (Cell c : cells) {
            int ink = Palette.alpha(ink(p.on, new float[]{c.x, c.y, c.w, c.h}), show);
            float y = c.y + rise;
            if (c.kind == KEY) {
                pen.text(c.label, c.x + c.w / 2, y + 47, c.label.length() > 1 ? SMALL : 34, ink, Pen.REGULAR, Pen.CENTER);
                continue;
            }
            float mid = c.x + 67;
            Object picture = c.glyph != 0 ? null : picture(c);
            if (c.mark != null) {
                pen.box(mid - 23, y + 5, 46, 68, 5, Palette.alpha(p.panel, show));
                if (picture != null) pen.image(picture, mid - 23, y + 5, 46, 68, show * c.seen);
            } else if (picture != null) {
                pen.image(picture, c.x + 16, y + 10, 103, 58, show * c.seen);
            } else if (c.glyph == LETTER) {
                pen.text(c.label.substring(0, 1).toUpperCase(Locale.US), mid, y + 56, 48, ink, Pen.DISPLAY, Pen.CENTER);
            } else if (c.glyph != 0) {
                glyph(pen, c.glyph, mid, y + c.h / 2, ink, 0.45f, 2.8f);
            }
            boolean two = !c.detail.isEmpty();
            pen.text(fit(c.label, two ? 29 : 32, Pen.REGULAR, c.w - 190), c.x + 146, y + (two ? 36 : 50), two ? 29 : 32, ink, Pen.REGULAR, Pen.LEFT);
            if (two) pen.text(fit(c.detail, 22, Pen.LIGHT, c.w - 190), c.x + 146, y + 64, 22, Palette.alpha(ink(p.rest, new float[]{c.x, c.y, c.w, c.h}), show), Pen.LIGHT, Pen.LEFT);
        }
    }

    // ---- small things

    private void highlight(Pen pen, float shift) {
        if (cursor > 0) pen.box(cx, cy + shift, cw, ch, Math.min(30, ch / 2), Palette.alpha(p.on, cursor));
    }

    /** A button's text colour: it turns as the highlight passes under it. */
    private int ink(int color, float[] b) {
        float w = Math.min(cx + cw, b[0] + b[2]) - Math.max(cx, b[0]);
        float h = Math.min(cy + ch, b[1] + b[3]) - Math.max(cy, b[1]);
        if (w <= 0 || h <= 0 || cursor <= 0) return color;
        return Palette.mix(color, p.base, cursor * w * h / (b[2] * b[3]));
    }

    /** Fast at first, then settling. */
    private static float out(float t) {
        float u = 1 - Math.max(0, Math.min(1, t));
        return 1 - u * u * u;
    }

    private String fit(String s, float size, int face, float width) {
        if (host.measure(s, size, face) <= width) return s;
        while (s.length() > 1 && host.measure(s + "…", size, face) > width) s = s.substring(0, s.length() - 1).trim();
        return s + "…";
    }

    static String last(App a, long now) {
        return a.opened > 0 ? "Last opened " + ago(now - a.opened) : a.before > 0 ? "Not opened lately" : "Not opened yet";
    }

    static String ago(long ms) {
        long m = Math.max(0, ms) / 60000;
        if (m < 1) return "just now";
        if (m < 60) return count(m, "minute");
        if (m < 1440) return count(m / 60, "hour");
        return m < 2880 ? "yesterday" : count(m / 1440, "day");
    }

    private static String count(long n, String unit) {
        return n + " " + unit + (n == 1 ? " ago" : "s ago");
    }

    private void glyph(Pen pen, int which, float x, float y, int color, float k, float thick) {
        if (which == FIND) {
            pen.ring(x - 7 * k, y - 7 * k, 26 * k, thick, color);
            pen.line(x + 12 * k, y + 12 * k, x + 36 * k, y + 36 * k, thick, color);
            return;
        }
        if (which == SECRET) {
            pen.ring(x - 21 * k, y + 21 * k, 14 * k, thick, color);
            pen.ring(x + 21 * k, y + 21 * k, 14 * k, thick, color);
        }
        float[] at = which == STORE
                ? new float[]{-34, -14, 34, -14, -34, -14, -40, 38, 34, -14, 40, 38, -40, 38, 40, 38, -16, -14, -10, -38, -10, -38, 10, -38, 10, -38, 16, -14}
                : which == PLUS ? new float[]{-26, 0, 26, 0, 0, -26, 0, 26}
                : which == SECRET ? new float[]{-46, -6, 46, -6, -27, -6, -19, -38, -19, -38, 19, -38, 19, -38, 27, -6, -7, 19, 7, 19}
                : new float[]{-44, -30, 44, -30, -44, 24, 44, 24, -44, -30, -44, 24, 44, -30, 44, 24, -20, 42, 20, 42};
        for (int i = 0; i < at.length; i += 4) {
            pen.line(x + at[i] * k, y + at[i + 1] * k, x + at[i + 2] * k, y + at[i + 3] * k, thick, color);
        }
    }
}
