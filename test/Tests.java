package dev.softhome;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Tests <fonts folder> [art folder]. Real artwork is checked too when a folder of it is given. */
public final class Tests {
    private static final long DAY = 86400000L, NOW = 1798578000000L;
    private static int passed, failed;

    /** Tests that don't depend on any others, so they can run at the same time. */
    private interface Part {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        Preview.fonts(new File(args[0]));
        List<Part> parts = new ArrayList<>();
        parts.add(() -> {
            ranking();
            homeButton();
            rules();
            MarkTests.run();
            remote();
            bookmarks();
            layout();
            mash();
            pointer();
            blocker(new File(args[0], "ads.bin"));
        });
        parts.addAll(Arrays.asList(Tests::art, Tests::logos, Tests::posters, Tests::pauses));
        for (int c : new int[]{0xFFFFFFFF, 0xFF000000, 0xFFF5C518, 0xFF0064FF, 0xFF00FF00, 0xFFFF0000, 0xFF808080, 0}) {
            parts.add(() -> readable("flat " + Integer.toHexString(c), new Art(flat(320, 180, c), 320, 180)));
            parts.add(() -> readable("icon " + Integer.toHexString(c), new Art(flat(96, 96, c), 96, 96)));
        }
        if (args.length > 1) for (File f : ArtSheet.sources(new File(args[1]))) parts.add(() -> readable(f.getName(), ArtSheet.read(f)));

        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<?>> all = new ArrayList<>();
        for (Part p : parts) {
            all.add(pool.submit(() -> {
                p.run();
                return null;
            }));
        }
        pool.shutdown();
        for (Future<?> f : all) f.get();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static synchronized void check(String what, boolean ok) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    // ---- which apps are used most

    private static Rank.Span span(String pkg, double fromDaysAgo, double toDaysAgo, double minutes) {
        return new Rank.Span(pkg, NOW - (long) (fromDaysAgo * DAY), NOW - (long) (toDaysAgo * DAY), minutes);
    }

    @SafeVarargs
    private static Map<String, Double> score(List<Rank.Span>... levels) {
        return Rank.score(Arrays.asList(levels), NOW);
    }

    private static void ranking() {
        List<Rank.Span> none = Collections.emptyList();
        double each = Rank.points(40, 1, 0.5) + Rank.points(60, 15, 12.5);
        check("a day in a week in a month is only counted once", Math.abs(each - score(
                Arrays.asList(span("a", 1, 0, 40)), Arrays.asList(span("a", 5, 0, 40)), Arrays.asList(span("a", 20, 0, 100))).get("a")) < 1e-9);
        // Exactly what the stick gave for YouTube, whose record ends 21 days after 1970, and for a short try of Hulu.
        Rank.Span youtube = new Rank.Span("youtube", NOW - (long) (21.1 * DAY), (long) (21.1 * DAY), 57.5);
        Map<String, Double> stick = score(Arrays.asList(span("hulu", 0.7, 0, 3.3)), Arrays.asList(span("hulu", 5.7, 0, 3.3)),
                Arrays.asList(youtube, span("hulu", 21.1, 0, 3.3)));
        check("an end given as a length is still a date", Math.abs(stick.get("youtube")
                - score(none, none, Arrays.asList(span("youtube", 21.1, 0, 57.5))).get("youtube")) < 0.5);
        check("an hour this month beats two short tries", stick.get("youtube") > stick.get("hulu") + 2 * Rank.OPEN);
        check("an hour this month doesn't beat two evenings", stick.get("youtube") < 2 * Rank.points(60, 1, 0));
        check("points halve every two weeks", Math.abs(Rank.points(30, 1, 14) / Rank.points(30, 1, 0) - 0.5) < 1e-9);
        check("under three minutes is only having a look", score(Arrays.asList(span("a", 1, 0, 2.9))).isEmpty());

        List<Rank.Span> days = new ArrayList<>();
        for (int d = 0; d < 7; d++) days.add(span("habit", d + 1, d, 30));
        days.add(span("film", 3, 2, 210));
        Map<String, Double> s = score(days);
        check("half an hour every day beats one long film", s.get("habit") > s.get("film"));

        List<Rank.Span> day = Arrays.asList(span("a", 1, 0, 60)), week = Arrays.asList(span("a", 5, 0, 60)), month = Arrays.asList(span("a", 20, 0, 60));
        double once = score(day).get("a"), all = score(day, week, month).get("a");
        check("the same hour isn't counted again by week and month", Math.abs(once - all) < 1e-9);
        double more = score(day, Arrays.asList(span("a", 5, 0, 200))).get("a");
        check("a week adds what the days don't cover", more > once);
        check("a month alone still counts", score(none, none, month).get("a") > 0);

        s = new HashMap<>();
        s.put("a", 10.0);
        s.put("b", 10.9);
        s.put("c", 1.0);
        s.put("gone", 99.0);
        Collection<String> apps = Arrays.asList("a", "b", "c", "unused");
        check("a near tie doesn't swap", Rank.front(apps, s, Arrays.asList("a"), 5).equals(Arrays.asList("a", "b", "c")));
        check("a clear lead does", Rank.front(apps, s, none(), 5).equals(Arrays.asList("b", "a", "c")));
        check("the row stops at its size", Rank.front(apps, s, none(), 2).size() == 2);
        check("opens fade too", Math.abs(Rank.opens(4, NOW - 28 * DAY, NOW) - 1) < 1e-9);
        for (int past = 0; past < 60; past += 7) {
            double old = Rank.points(20, 1, past), taken = Rank.points(20, 1, 0);
            check("points taken back stay away after " + past + " days", Rank.left(old, taken, NOW - past * DAY, NOW) == 0);
            check("and later use counts in full", Math.abs(Rank.left(old + 1, taken, NOW - past * DAY, NOW) - 1) < 1e-6);
        }
        check("only a part can be taken back", Math.abs(Rank.left(3.6, 1.7, NOW, NOW) - 1.9) < 1e-9);
        check("points from opens can be kept without the opens", Math.abs(Rank.left(0.57, 0.57 - 1.48, NOW, NOW) - 1.48) < 1e-9);
        check("also if Android has no record", Math.abs(Rank.left(0, -0.47, NOW, NOW) - 0.47) < 1e-9);
        check("and they fade like the others", Math.abs(Rank.left(0, -1, NOW - 14 * DAY, NOW) - 0.5) < 1e-9);
    }

    private static List<String> none() {
        return Collections.emptyList();
    }

    // ---- telling the Home button from a visit to settings (lines copied from the stick)

    private static final String START = "I/ActivityManager(  995): START u0 {act=android.intent.action.MAIN cat=[android.intent.category.HOME] flg=0x10200000 cmp=com.amazon.tv.launcher/.ui.HomeActivity_vNext (has extras)} from uid ";
    private static final String KEY = START + "1000 on display 0", FORWARD = START + "32080 on display 0";
    private static final String SETTINGS = "I/ActivityManager(  995): START u0 {act=android.settings.SETTINGS flg=0x10000000 cmp=com.amazon.tv.launcher/.ui.SettingsActivity} from uid 2000 on display 0";

    private static String shown(String component) {
        return "I/am_resume_activity( 1006): [0,716546713,2423," + component + "]";
    }

    private static void homeButton() {
        String amazon = "com.amazon.tv.launcher/.ui.HomeActivity_vNext";
        Watch w = new Watch();
        check("the Home button", w.line(KEY) == Watch.HOME);
        check("Home while Amazon's screen is open", w.line("I/am_new_intent( 995): [0,1,2," + amazon + ",android.intent.action.MAIN,NULL,NULL,270532608]") == Watch.HOME);
        check("Amazon's screen coming to the front", w.line(shown(amazon)) == Watch.FRONT && Watch.amazonHome(w.front));

        check("opening settings", w.line(SETTINGS) == Watch.VISIT);
        check("settings hands over to Amazon's screen", w.line(FORWARD) == Watch.VISIT);
        check("which comes to the front", w.line(shown(amazon)) == Watch.VISIT);
        check("a settings page", w.line(shown("com.amazon.tv.settings.v2/.tv.network.NetworkActivity")) == Watch.FRONT);
        check("back from that page", w.line(shown(amazon)) == Watch.VISIT);
        check("Home leaves settings", w.line(KEY) == Watch.HOME);
        check("and settings is forgotten", w.line(shown(amazon)) == Watch.FRONT);

        w.line(SETTINGS);
        check("an app opened from there", w.line(shown("com.netflix.ninja/.MainActivity")) == Watch.FRONT);
        check("closing it doesn't land on Amazon's screen", w.line(shown(amazon)) == Watch.FRONT);
        check("an app that starts cold", w.line("I/am_restart_activity( 1006): [0,299695091,2422,com.hulu.plus/.MainActivity]") == Watch.FRONT && w.front.equals("com.hulu.plus/.MainActivity"));

        w.line(shown("com.amazon.venezia/.deeplink.UriMatchActivity"));
        check("the Appstore searches inside Amazon's screen", w.line("I/ActivityManager( 1006): START u0 {act=com.amazon.tv.action.NAVIGATE_TO_GAMES cat=[android.intent.category.DEFAULT] cmp=" + amazon + "} from uid 32089 on display 0") == Watch.VISIT);
        check("which stays in front", w.line(shown(amazon)) == Watch.VISIT
                && w.line("I/am_new_intent( 1006): [0,1066937384,2424," + amazon + ",com.amazon.tv.action.NAVIGATE_TO_GAMES,NULL,NULL,272629760]") == Watch.VISIT);
        check("until Home is pressed", w.line(KEY) == Watch.HOME && w.line(shown(amazon)) == Watch.FRONT);

        w.line(SETTINGS);
        w.line(shown("com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity"));
        check("closing Chrome doesn't land on Amazon's screen either", w.line(shown(amazon)) == Watch.FRONT);

        w.visit();
        check("choosing Amazon Home stays there", w.line(FORWARD) == Watch.VISIT && w.line(shown(amazon)) == Watch.VISIT);
        for (String junk : new String[]{"", "--------- beginning of system", "I/am_resume_activity( 1): [", "I/am_resume_activity( 1): ]["}) {
            check("junk is ignored", w.line(junk) == Watch.NOTHING);
        }
    }

    private static void rules() {
        check("Amazon's tools are hidden", Rules.clutter("com.amazon.tv.settings.v2") && Rules.clutter("com.amazon.ftv.profilepicker"));
        check("apps people watch are not", !Rules.clutter("com.amazon.firebat") && !Rules.clutter("com.amazon.firetv.youtube") && !Rules.clutter("com.netflix.ninja"));
        check("Prime Video's player is not an app of its own", Rules.hide("com.amazon.avod", "FireTV Player") && !Rules.hide("com.amazon.avod", "Prime Video") && !Rules.system("com.amazon.avod"));
        check("Chrome is an app, not a part of Android", !Rules.system("com.android.chrome") && Rules.system("com.android.settings") && Rules.system("com.amazon.tv.settings.v2"));
        check("live TV apps are spotted", Rules.liveTv("tv.pluto.android", "Pluto TV") && !Rules.liveTv("com.netflix.ninja", "Netflix"));
    }

    // ---- the remote

    /** A stick with this many apps. The first few count as used. */
    private static final class Stick extends Quiet {
        final Ui ui;
        final List<App> all = new ArrayList<>();
        final List<String> best = new ArrayList<>();

        Stick(int apps, int used) {
            for (int i = 0; i < apps; i++) {
                App a = new App();
                a.pkg = "app" + i;
                a.label = "App " + (char) ('A' + i % 26) + (i > 25 ? i : "");
                a.opened = i % 4 == 0 ? NOW - i * DAY : 0;
                a.searchable = i % 5 == 0;
                all.add(a);
            }
            for (int i = 0; i < used; i++) best.add("app" + (apps - 1 - i));
            ui = new Ui(this, true);
            ui.setApps(all);
        }

        @Override
        public List<App> mostUsed(List<App> apps, int n) {
            List<App> out = new ArrayList<>();
            for (String b : best) for (App a : apps) if (a.pkg.equals(b) && out.size() < n) out.add(a);
            return out;
        }

        String at() {
            Ui.Cell c = ui.current();
            return c == null ? "" : c.item == null ? c.key : c.item.key();
        }

        /** The row with this key, whatever it is about. */
        Ui.Cell row(String key) {
            for (Ui.Cell c : ui.cells) if (c.item == null ? c.key.equals(key) : c.item.key().equals(key)) return c;
            return null;
        }

        void settle() {
            int frames = 0;
            while (ui.step(frames * 16) && frames < 2000) frames++;
            check("everything comes to rest", frames < 2000);
        }
    }

    private static List<String> row(Ui ui, float y) {
        List<String> out = new ArrayList<>();
        for (Ui.Cell c : ui.cells) if (c.y == y && c.app != null) out.add(c.app.pkg);
        return out;
    }

    private static void remote() {
        Stick s = new Stick(17, 5);
        Ui ui = s.ui;
        check("the front row is the most used, in order", row(ui, 0).equals(s.best.subList(0, 4)));
        check("and ends with the web", ui.cells.get(4).item == ui.web && ui.cells.get(4).y == 0);
        check("every app is there once", ui.cells.size() == 18 && new HashSet<>(ids(ui)).size() == 17);
        check("Home starts on the most used app", s.at().equals("app16"));
        for (int i = 0; i < 6; i++) ui.move(Ui.RIGHT);
        check("right stops at the end of the row", s.at().equals("web"));
        ui.hold();
        check("the web has nothing to hold", ui.options().length == 0 && ui.zone == Ui.CELLS);
        ui.ok();
        check("and opens the browser", s.log.contains("web"));
        ui.calm();
        ui.move(Ui.DOWN);
        ui.move(Ui.UP);
        check("down and up come back to the same tile", s.at().equals("web"));
        ui.move(Ui.UP);
        check("up from the front row reaches the tabs", ui.zone == Ui.TABS);
        for (int i = 0; i < 3; i++) ui.move(Ui.RIGHT);
        ui.ok();
        check("settings opens from the tabs", ui.tab == Ui.SETTINGS && s.at().equals("sys"));
        ui.ok();
        check("and opens Fire TV settings", s.log.contains("settings"));
        ui.back();
        ui.back();
        check("back twice goes Home", ui.tab == Ui.HOME && ui.zone == Ui.CELLS && s.at().equals("app16"));

        ui.move(Ui.RIGHT);
        ui.hold();
        check("holding OK shows options", ui.zone == Ui.OPTIONS && ui.options().length == 4);
        ui.move(Ui.RIGHT);
        ui.ok();
        check("hiding an app takes it off the page", !ids(ui).contains("app15") && ui.cells.size() == 17);
        check("and the front row fills up again", row(ui, 0).size() == 4 && ui.cells.get(4).item == ui.web);
        ui.showHidden = true;
        ui.refresh();
        check("show hidden brings it back at the end", ids(ui).contains("app15") && !row(ui, 0).contains("app15"));

        s = new Stick(17, 2);
        check("a short history is topped up with the latest opened", row(s.ui, 0).equals(Arrays.asList("app16", "app15", "app0", "app4")));
        App known = new App(), old = new App();
        known.opened = NOW - 3600000;
        known.before = old.before = NOW;                     // Android's record, moved forward by a restart
        check("the last opening is one Soft Home saw", Ui.last(known, NOW).equals("Last opened 1 hour ago"));
        check("a time from Android alone isn't shown", Ui.last(old, NOW).equals("Not opened lately"));
        check("an app without any record", Ui.last(new App(), NOW).equals("Not opened yet"));
        s = new Stick(3, 3);
        check("three apps make one row with the web", s.ui.cells.size() == 4 && s.ui.cells.get(3).y == 0);

        s = new Stick(17, 5);
        s.best.remove(0);
        s.ui.ranked();
        check("new usage changes the row while nobody is steering", s.at().equals("app15"));
        s.ui.move(Ui.RIGHT);
        s.best.remove(0);
        s.ui.ranked();
        check("but never while someone is", row(s.ui, 0).get(0).equals("app15"));
        s.ui.goHome();
        check("it catches up at the next Home press", row(s.ui, 0).get(0).equals("app14") && s.at().equals("app14"));

        s.ui.move(Ui.RIGHT);
        String on = s.at();
        List<App> fewer = new ArrayList<>(s.all);
        fewer.remove(0);
        s.ui.setApps(fewer);
        check("an app being removed doesn't move the focus", s.at().equals(on));
        s.ui.ok();
        check("OK opens the app", s.log.contains("open " + on));

        s.ui.move(Ui.UP);
        for (int i = 0; i < 4; i++) s.ui.move(Ui.RIGHT);
        s.ui.type("x");
        check("typing works as soon as the search page is open", s.ui.cells.size() > 39);
        s.ui.erase();
        s.ui.move(Ui.UP);
        s.ui.ok();
        for (char c : "app d".toCharArray()) s.ui.type("" + c);
        check("search finds the app", s.ui.cells.get(39).app != null && s.ui.cells.get(39).label.equals("App D"));
        App found = s.ui.cells.get(39).app;
        found.hidden = true;
        s.ui.refresh();
        check("search leaves out hidden apps", s.ui.cells.get(39).app != found);
        found.hidden = false;
        s.ui.refresh();
        s.settle();
    }

    // ---- bookmarks

    private static Mark movie(String label, String entry) {
        Mark m = new Mark();
        m.movie = true;
        m.id = "found " + label;
        m.label = label;
        m.about = "2008 film by Christopher Nolan";
        m.entry = entry;
        return m;
    }

    /** A stick with Netflix, Chrome and Silk among its apps, on the Bookmarks page. */
    private static Stick onBookmarks() {
        Stick s = new Stick(9, 3);
        String[] real = {"com.netflix.ninja", "Netflix", "com.android.chrome", "Chrome", "com.amazon.cloud9", "Silk Browser"};
        for (int i = 0; i < 3; i++) {
            s.all.get(i + 1).pkg = real[2 * i];
            s.all.get(i + 1).label = real[2 * i + 1];
        }
        s.ui.setApps(s.all);
        s.ui.setMarks(new ArrayList<>(Arrays.asList(Mark.incognito())));
        s.ui.move(Ui.UP);
        s.ui.move(Ui.RIGHT);
        s.ui.move(Ui.DOWN);
        return s;
    }

    private static void press(Ui ui, String key) {
        for (int i = 0; i < ui.cells.size(); i++) {
            if (!ui.cells.get(i).id().equals(key)) continue;
            ui.zone = Ui.CELLS;
            ui.sel = i;
            ui.ok();
            return;
        }
        check("there is a " + key + " to press", false);
    }

    private static void bookmarks() {
        Stick s = onBookmarks();
        Ui ui = s.ui;
        check("Bookmarks is next to Home", ui.tab == Ui.MARKS && s.at().equals("movie"));
        ui.move(Ui.DOWN);
        check("websites are below, starting with Incognito", s.at().equals("incognito"));
        ui.hold();
        check("which can only be opened or removed", ui.options().length == 2 && ui.act == 0);
        ui.back();
        ui.ok();
        check("and opens", s.log.contains("open incognito"));

        // a movie, by its name
        press(ui, "movie");
        check("adding a movie starts with an empty page", ui.step == Ui.MOVIE && ui.query.isEmpty());
        for (char c : "dark".toCharArray()) ui.type("" + c);
        check("every letter asks again", s.log.contains("find d") && s.log.contains("find dark"));
        ui.found("dar", Arrays.asList(movie("Too late", "Q9")), "");
        check("an answer to an older question is ignored", !ui.cells.toString().isEmpty() && s.row("found Too late") == null);
        List<Mark> dark = Arrays.asList(movie("The Dark Knight", "Q1"), movie("Dark", "Q2"));
        ui.found("dark", dark, "");
        check("the answers are listed, best first", s.row("found The Dark Knight").y < s.row("found Dark").y && s.row("found Dark").y < s.row("typed").y);
        ui.type("x");
        check("they go when something else is typed", s.row("found Dark") == null && s.row("typed") != null);
        ui.erase();
        ui.found("dark", dark, "");
        ui.found("dark", dark, "");
        check("a second answer to the same question is fine", s.row("found Dark") != null);
        press(ui, "m:found The Dark Knight");
        check("then it asks for the app", ui.step == Ui.WHERE && ids(ui).contains("com.netflix.ninja"));
        check("without the browsers", !ids(ui).contains("com.android.chrome") && !ids(ui).contains("com.amazon.cloud9"));
        check("and there is nothing to hold", ui.options().length == 0);
        ui.back();
        check("back returns to the answers", ui.step == Ui.MOVIE && ui.query.equals("dark") && s.row("found Dark") != null);
        press(ui, "m:found The Dark Knight");
        press(ui, "a:com.netflix.ninja");
        Mark saved = ui.marks.get(1);
        check("it is saved with its app", ui.marks.size() == 2 && saved.pkg.equals("com.netflix.ninja") && saved.todo && s.log.contains("keep 2"));
        check("and the focus is on it", ui.step == Ui.LIST && s.at().equals(saved.id) && !saved.id.startsWith("found"));
        Ruler before = new Ruler(), after = new Ruler();
        s.settle();
        ui.draw(before);
        saved.code = 1;
        ui.refresh();
        s.settle();
        ui.draw(after);
        check("when its poster arrives, the background changes too", "page".equals(before.back) && after.back == saved);
        ui.ok();
        check("OK opens it", s.log.contains("open " + saved.id));

        // the same one again, and one that is only a name
        saved.link = "https://www.netflix.com/title/1";
        ui.setMarks(ui.marks);
        press(ui, "movie");
        ui.type("d");
        ui.found("d", Arrays.asList(movie("The Dark Knight", "Q1")), "");
        press(ui, "m:found The Dark Knight");
        press(ui, "a:app0");
        check("a movie is there once, and its old page is forgotten", ui.marks.size() == 2 && saved.pkg.equals("app0") && saved.link.isEmpty());
        press(ui, "movie");
        for (char c : "the office".toCharArray()) ui.type("" + c);
        ui.found("the office", new ArrayList<>(), "No connection");
        press(ui, "typed");
        press(ui, "a:app0");
        check("a name on its own can be saved", ui.marks.get(2).label.equals("The Office") && ui.marks.get(2).movie);
        check("two at the same moment are still two", !ui.marks.get(2).id.equals(saved.id));

        // options
        ui.hold();
        check("a movie can change its app", Arrays.asList(ui.options()).equals(Arrays.asList("Open", "Change app", "Remove")) && ui.act == 1);
        ui.ok();
        check("which starts on the one it has", ui.step == Ui.WHERE && s.at().equals("app0"));
        ui.back();
        check("back leaves it as it was", ui.step == Ui.LIST && s.at().equals(ui.marks.get(2).id));
        ui.hold();
        ui.move(Ui.RIGHT);
        ui.ok();
        check("removing asks first", ui.marks.size() == 3 && !ui.options()[2].equals("Remove"));
        ui.move(Ui.LEFT);
        ui.move(Ui.RIGHT);
        ui.ok();
        check("and asks again after a change of mind", ui.marks.size() == 3);
        ui.ok();
        check("then it is gone", ui.marks.size() == 2 && ui.zone == Ui.CELLS && s.log.contains("keep 2"));

        // websites
        press(ui, "site");
        ui.type(" ");
        ui.type("e");
        ui.type("s");
        ui.type("p");
        ui.type("n");
        check("an address has no spaces", ui.query.equals("espn"));
        press(ui, "s:https://espn.com");
        Mark site = ui.marks.get(2);
        check("a website is saved", !site.movie && site.link.equals("https://espn.com") && site.label.equals("ESPN") && s.at().equals(site.id));
        ui.hold();
        check("it can open in the other browsers", Arrays.asList(ui.options()).equals(Arrays.asList("Open", "Open in Chrome", "Open in Silk", "Remove")) && ui.act == 1);
        ui.ok();
        check("in Chrome", s.log.contains("open " + site.id + " in com.android.chrome"));
        ui.hold();
        ui.move(Ui.RIGHT);
        ui.ok();
        check("in Silk", s.log.contains("open " + site.id + " in com.amazon.cloud9"));
        ui.back();
        ui.ok();
        check("and in our own", s.log.contains("open " + site.id));
        press(ui, "web");
        check("the web can be browsed without a bookmark", s.log.contains("web"));
        press(ui, "site");
        for (String k : new String[]{"e", "s", "p", "n", ".", "com"}) ui.type(k);
        press(ui, "s:https://espn.com");
        check("the same website isn't added twice", ui.marks.size() == 3 && s.at().equals(site.id));
        press(ui, "site");
        check("Incognito isn't offered twice", s.row("secret") == null);
        ui.back();
        check("back from there is the button it started from", ui.step == Ui.LIST && s.at().equals("site"));
        ui.setMarks(new ArrayList<>());
        press(ui, "site");
        press(ui, "secret");
        check("but can be brought back", ui.marks.size() == 1 && ui.marks.get(0).secret());

        ui.share("https://a.example/page");
        ui.share("https://a.example/page");
        check("a page shared by another app is saved once", ui.marks.size() == 2 && ui.marks.get(1).link.equals("https://a.example/page") && ui.marks.get(1).todo);

        press(ui, "movie");
        ui.type("x");
        ui.goHome();
        check("Home leaves all of that", ui.tab == Ui.HOME && ui.step == Ui.LIST && ui.query.isEmpty());
        s.settle();
    }

    // ---- the browser

    /** Steers for this long, sixty frames a second, and returns how far the page scrolled down. */
    private static float steer(Pointer p, int ms) {
        float down = 0;
        for (int t = 0; t < ms; t += 16) {
            p.step(16);
            down += p.scrollY;
        }
        return down;
    }

    /** Steers until the address bar is asked for, on a page that is at its top or not. Returns after how long, or -1. */
    private static int past(Pointer p, boolean top, int ms) {
        for (int t = 0; t < ms; t += 16) {
            p.step(16);
            if (p.past(top)) return t;
        }
        return -1;
    }

    private static void pointer() {
        Pointer p = new Pointer();
        float x = p.x, y = p.y;
        p.press(1, 0);
        p.release(1, 0);
        steer(p, 500);
        check("the shortest tap moves the pointer a little: " + (p.x - x), p.x - x > 8 && p.x - x < 16 && p.y == y && !p.moving());
        p.press(1, 0);
        steer(p, 100);
        p.release(1, 0);
        float tap = p.x;
        steer(p, 500);
        check("it stops when the button comes up", p.x == tap);

        p = new Pointer();
        p.x = 0;
        p.press(1, 0);
        steer(p, 300);
        float first = p.x;
        steer(p, 700);
        float before = p.x;
        steer(p, 300);
        check("it gets faster while it is held", p.x - before > 3 * first);
        p = new Pointer();
        p.x = 0;
        p.press(1, 0);
        int ms = 0;
        for (; p.x < Pointer.W - 1 && ms < 5000; ms += 16) p.step(16);
        check("it crosses the screen in under two seconds: " + ms, ms > 1200 && ms < 2000);
        check("and stays on it", p.x == Pointer.W - 1 && p.scrollY == 0);

        p = new Pointer();
        p.press(0, 1);
        float scrolled = steer(p, 3000);
        check("the page scrolls at the bottom edge: " + scrolled, p.y == Pointer.H - 1 && scrolled > 1000);
        p.press(0, -1);
        check("and not on the way back up", steer(p, 300) == 0 && p.y < Pointer.H - 1);
        p.release(0, 1);
        check("a button that was replaced doesn't stop it", p.moving());
        p.stop();
        check("losing the screen does", !p.moving());

        p = new Pointer();
        p.x = 100;
        p.press(1, 0);
        steer(p, 800);
        x = p.x;
        y = p.y;
        p.press(0, 1);
        steer(p, 160);
        float turned = p.y - y;
        Pointer q = new Pointer();
        q.press(0, 1);
        steer(q, 160);
        check("a corner keeps some speed", p.x == x && turned > 1.5f * (q.y - Pointer.H / 2f));
        p.step(100000);
        check("a frame that comes late is no leap", p.y - y - turned < 100);

        // past the top of a page there is the address bar
        p = new Pointer();
        p.press(0, -1);
        check("on the way up it doesn't come", past(p, true, 400) < 0 && p.y > 0);
        while (p.y > 0) p.step(16);
        int wait = past(p, true, 3000);
        check("holding on at the top brings it: " + wait, wait > 250 && wait < 700);
        check("once", past(p, true, 3000) < 0);
        p.yielded();
        wait = past(p, true, 3000);
        check("or again, when it was a box on the page that scrolled: " + wait, wait > 250 && wait < 700);
        p.release(0, -1);
        steer(p, 100);
        p.press(0, -1);
        check("another press at the top brings it at once", past(p, true, 100) == 0);
        p.release(0, -1);
        steer(p, 100);
        p.press(0, -1);
        check("a page that can still scroll does that instead", past(p, false, 3000) < 0);
        wait = past(p, true, 3000);
        check("and it comes a moment after the page has stopped: " + wait, wait > 250 && wait < 700);
        for (int[] way : new int[][]{{0, 1}, {1, 0}, {-1, 0}}) {
            p = new Pointer();
            p.y = 0;
            p.press(way[0], way[1]);
            check("no other direction brings it", past(p, true, 3000) < 0);
        }
    }

    private static void blocker(File file) throws Exception {
        Blocker b = new Blocker(java.nio.file.Files.readAllBytes(file.toPath()));
        for (String ad : new String[]{"doubleclick.net", "ad.doubleclick.net", "x.y.Doubleclick.net.", "googlesyndication.com", "pagead2.googlesyndication.com",
                "popads.net", "www.popads.net", "popcash.net", "exoclick.com", "propellerads.com", "taboola.com",
                "12ezo5v60.com", "fvcwqkkqmuv.com", "ybs2ffs7v.com"}) check(ad + " is an ad", b.blocks(ad));
        for (String good : new String[]{"google.com", "www.wikipedia.org", "duckduckgo.com", "youtube.com", "i.ytimg.com", "googlevideo.com", "abcnews.com",
                "espn.com", "cloudflare.com", "cdnjs.cloudflare.com", "cdn.jsdelivr.net", "code.jquery.com", "archive.org", "com", "net", "", "192.168.1.59"}) {
            check(good + " is no ad", !b.blocks(good));
        }
        check("no address is no ad", !b.blocks(null));
        java.util.Random r = new java.util.Random(5);
        int wrong = 0;
        for (int i = 0; i < 200000; i++) if (b.blocks(Long.toString(r.nextLong() >>> 1, 36) + ".com")) wrong++;
        check("made-up names aren't mistaken for ads: " + wrong, wrong == 0);
        check("an empty list blocks nothing", !new Blocker(new byte[0]).blocks("popads.net"));
        List<String> three = Arrays.asList("a.com", "B.net", "c.d.org");
        Blocker small = new Blocker(Blocker.pack(three));
        check("a list finds all it was made of", small.blocks("a.com") && small.blocks("b.net") && small.blocks("e.c.d.org") && !small.blocks("d.org") && !small.blocks("aa.com"));

        Collection<String> rules = AdList.rules(Arrays.asList("||a.com^", "||b.net^$third-party", "||c.org^$popup,third-party", "||d.com^$image", "||e.com/ads/*",
                "##.banner", "||f.com^", "@@||x.f.com^$document", "||g.co.uk^", "@@||g.co.uk/player.js$script", "||h.com^$domain=i.com", "! ||j.com^"));
        check("a filter list gives whole servers, but none with exceptions: " + rules, rules.toString().equals("[a.com, b.net, c.org]"));

        check("the same website", Blocker.same("www.bbc.co.uk", "news.bbc.co.uk") && Blocker.same("a.example.com", "example.com") && Blocker.same("t.co", "t.co"));
        check("other websites", !Blocker.same("bbc.co.uk", "itv.co.uk") && !Blocker.same("a.com", "b.com") && !Blocker.same("192.168.1.59", "10.0.68.59") && !Blocker.same("", ""));

        check("a click on nothing can't turn the page into an ad", Blocker.takeover("films.example", "ad.example", true, false, ""));
        check("nor can a click on one of its own links", Blocker.takeover("films.example", "ad.example", true, false, "www.films.example"));
        check("a link leads where it says", !Blocker.takeover("films.example", "player.example", true, false, "www.player.example"));
        check("and its redirects go on from there", !Blocker.takeover("films.example", "other.example", true, true, "player.example"));
        check("a page may move within its website", !Blocker.takeover("films.example", "www.films.example", true, false, ""));
        check("a page nobody clicked may send its visitor on", !Blocker.takeover("short.example", "long.example", false, false, ""));

        String q = "https://find.example/?q=";
        check("an address is opened", Links.wanted("espn.com", q).equals("https://espn.com") && Links.wanted(" HTTP://a.b/C ", q).equals("http://a.b/C"));
        check("words are searched for", Links.wanted("the dark knight", q).equals(q + "the+dark+knight") && Links.wanted("espn", q).equals(q + "espn"));
        check("so is a question with a dot in it", Links.wanted("what is node.js", q).equals(q + "what+is+node.js") && Links.wanted("hello.", q).equals(q + "hello."));
        check("and anything that can't be an address", Links.wanted("a..b", q).equals(q + "a..b") && Links.wanted("javascript:alert(1.2)", q).startsWith(q));
    }

    private static List<String> ids(Ui ui) {
        List<String> out = new ArrayList<>();
        for (Ui.Cell c : ui.cells) if (c.app != null) out.add(c.app.pkg);
        return out;
    }

    // ---- nothing off the page, whatever is on it

    /** Remembers what was drawn outside the page. */
    private static final class Ruler implements Pen {
        String bad, large = "";
        final List<String> lines = new ArrayList<>();      // of the name
        Object back;          // the picture that fills the screen
        int pictures;

        private void inside(String what, float x0, float x1, int color) {
            if (color >>> 24 > 8 && (x0 < 40 || x1 > 1880)) bad = what + " from " + x0 + " to " + x1;
        }

        @Override
        public void clear(int color) {
        }

        @Override
        public void box(float x, float y, float w, float h, float r, int color) {
            if (w < 1900) inside("box", x, x + w, color);
        }

        @Override
        public void frame(float x, float y, float w, float h, float r, float thick, int color) {
            inside("frame", x, x + w, color);
        }

        @Override
        public void line(float x0, float y0, float x1, float y1, float thick, int color) {
        }

        @Override
        public void ring(float x, float y, float r, float thick, int color) {
        }

        @Override
        public void text(String s, float x, float y, float size, int color, int face, int align) {
            if (size >= 50 && y < 500 && face == DISPLAY) {
                large += s;
                lines.add(s);
            }
            float w = new Quiet().measure(s, size, face), left = align == LEFT ? x : align == CENTER ? x - w / 2 : x - w;
            inside("text \"" + s + "\"", left, left + w, color);
        }

        @Override
        public void image(Object image, float x, float y, float w, float h, float alpha) {
            if (w >= 1900) back = image;
            pictures++;
            if (Float.isNaN(alpha) || alpha < 0 || alpha > 1.0001f) bad = "alpha " + alpha;
        }

        @Override
        public void glow(float x, float y, float w, float h, int color, float alpha) {
        }

        @Override
        public void shine(float x, float y, float w, float h, float r, float at) {
            if (at < 0 || at > 1) bad = "shine " + at;
        }
    }

    private static void layout() {
        Stick s = new Stick(17, 5);
        s.all.get(16).label = "An app with a very long name that nobody could ever read from the sofa";
        s.all.get(16).about = "And a description that goes on for much longer than there is any room for on the screen at all";
        Mark longName = movie("Dr. Strangelove or: How I Learned to Stop Worrying and Love the Bomb", "Q1"), site = new Mark();
        longName.pkg = "app16";
        site.id = "site";
        site.label = "A website with a name that nobody could ever read from the sofa";
        site.link = "https://example.org/with/a/very/long/address/that/goes/on/and/on/for/much/longer/than/there/is/room";
        List<Mark> marks = new ArrayList<>(Arrays.asList(longName, site, Mark.incognito()));
        for (int i = 0; i < 12; i++) {
            marks.add(movie("Movie " + i, ""));
            marks.get(marks.size() - 1).id = "m" + i;
            marks.get(marks.size() - 1).code = i % 2;
        }
        s.ui.setMarks(marks);
        for (int tab = 0; tab < 5; tab++) {
            s.ui.refresh();
            for (int step = 0; step < 3; step++) {
                s.settle();
                Ruler r = new Ruler();
                s.ui.draw(r);
                check("page " + tab + " step " + step + " fits: " + r.bad, r.bad == null);
                if (step == 0) s.ui.hold();
                if (step == 1) s.ui.say("Couldn't open that");
            }
            s.ui.zone = Ui.TABS;
            s.ui.move(Ui.RIGHT);
            s.ui.move(Ui.DOWN);
        }
        for (int step = Ui.LIST; step <= Ui.WHERE; step++) {
            for (int full = 0; full < 3; full++) {
                Stick b = onBookmarks();
                b.ui.setMarks(new ArrayList<>(full == 0 ? new ArrayList<>() : marks));
                if (step == Ui.SITE) press(b.ui, "site");
                else if (step != Ui.LIST) press(b.ui, "movie");
                if (full > 0) for (char c : "wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww".toCharArray()) b.ui.type("" + c);
                if (full > 1) b.ui.found(b.ui.query, Arrays.asList(longName, movie("B", ""), movie("C", ""), movie("D", ""), movie("E", ""), movie("F", "")), "");
                if (full == 1) b.ui.found(b.ui.query, new ArrayList<>(), "Couldn't reach Wikipedia. Check the stick's internet connection");
                if (step == Ui.WHERE && full > 0) press(b.ui, "typed");
                b.settle();
                Ruler r = new Ruler();
                b.ui.draw(r);
                check("bookmarks step " + step + " with " + full + " fits: " + r.bad, r.bad == null);
                for (Ui.Cell c : b.ui.cells) check("cell " + c.id() + " is on the page", c.x >= 60 && c.x + c.w <= 1860 && (step == Ui.LIST || step == Ui.WHERE || c.y + c.h <= 1030));
            }
        }
        // Android rounds the width of every letter, so a text can be wider than its size says
        Stick rough = onBookmarks();
        rough.rounds = true;
        for (String name : new String[]{"The Dark Knight", "Spider-Man: Into the Spider-Verse", "Everything Everywhere All at Once", "Oppenheimer"}) {
            Mark m = movie(name, "");
            m.pkg = "app0";
            rough.ui.setMarks(new ArrayList<>(Arrays.asList(m)));
            rough.ui.sel = 0;
            rough.settle();
            Ruler r = new Ruler();
            rough.ui.draw(r);
            check(name + " is written out: " + r.large, !r.large.contains("…") && r.large.replace(" ", "").equals(name.replace(" ", "")));
        }
        // A name only gets a second line when it would be small on one, and then both are about as long
        String[][] names = {{"Add a movie or show"}, {"Avengers: Endgame"}, {"Guardians of", "the Galaxy Vol. 3"}, {"The Lord of the Rings:", "The Two Towers"}};
        for (String[] name : names) {
            Mark m = movie(String.join(" ", name), "");
            m.pkg = "app0";
            Stick one = onBookmarks();
            one.ui.setMarks(new ArrayList<>(Arrays.asList(m)));
            one.ui.sel = 0;
            one.settle();
            Ruler r = new Ruler();
            one.ui.draw(r);
            check(m.label + " is split evenly: " + r.lines, r.lines.equals(Arrays.asList(name)));
        }
        Stick empty = new Stick(0, 0);
        empty.settle();
        Ruler r = new Ruler();
        empty.ui.draw(r);
        check("a stick with no apps", r.bad == null);
    }

    /** Presses keys at random for a long time, on all sorts of sticks. */
    private static void mash() {
        Random dice = new Random(7);
        for (int round = 0; round < 60; round++) {
            Stick s = round % 2 == 0 ? new Stick(dice.nextInt(40), dice.nextInt(8)) : onBookmarks();
            Ruler r = new Ruler();
            long t = 0;
            for (int i = 0; i < 1500; i++) {
                int k = dice.nextInt(40);
                if (k < 24) s.ui.move(k % 4);
                else if (k < 28) s.ui.ok();
                else if (k < 30) s.ui.hold();
                else if (k < 32) s.ui.back();
                else if (k == 32) s.ui.goHome();
                else if (k == 33) s.ui.type("" + (char) ('a' + dice.nextInt(26)));
                else if (k == 34) s.ui.ranked();
                else if (k == 35) s.ui.setApps(new ArrayList<>(s.all.subList(0, dice.nextInt(s.all.size() + 1))));
                else if (k == 36) s.slow = !s.slow;
                else if (k == 37) s.ui.found(s.ui.query.trim(), Arrays.asList(movie("Movie " + dice.nextInt(9), "Q" + dice.nextInt(9)), movie("Show", "")), "");
                else s.ui.erase();
                s.ui.step(t += dice.nextInt(60));
                if (i % 5 == 0) s.ui.draw(r);
                if (!s.ui.cells.isEmpty() && s.ui.current() == null) r.bad = "lost the focus";
                Set<String> once = new HashSet<>();
                for (Mark m : s.ui.marks) if (!once.add(m.id)) r.bad = "two bookmarks called " + m.id;
                for (Mark m : s.ui.marks) if (m.movie && m.pkg.isEmpty()) r.bad = "a movie without an app";
                if (r.bad != null) break;
            }
            s.slow = false;
            s.settle();
            check("round " + round + ": " + r.bad, r.bad == null);
        }
    }

    // ---- artwork

    private static int[] flat(int w, int h, int color) {
        int[] px = new int[w * h];
        Arrays.fill(px, color);
        return px;
    }

    private static void art() {
        readable("one pixel", new Art(new int[]{0xFF123456}, 1, 1));
        int[] tile = new Art(flat(320, 180, 0xFFFFFFFF), 320, 180).tile(true, 0xFF1B1D20, 20);
        check("tile corners are see-through", tile[0] >>> 24 == 0 && tile[tile.length - 1] >>> 24 == 0);
        check("white tiles are dark on a dark page", (tile[tile.length / 2 + 100] & 255) < 60);
        int[] black = new Art(flat(320, 180, 0xFF000000), 320, 180).cover(true, 0xFF0D0E10), page = Art.page(true, 0xFF0D0E10, Art.NEUTRAL);
        int darker = 0;
        for (int i = 0; i < page.length; i++) if (light(black[i]) < light(page[i]) - 0.004) darker++;
        check("black art leaves no hole in the page", darker == 0);
    }

    /** A disc on nothing, in one colour or in four quarters. */
    private static int[] disc(int size, int... colors) {
        int[] px = new int[size * size];
        for (int y = 0, i = 0; y < size; y++) {
            for (int x = 0; x < size; x++, i++) {
                double far = Math.hypot(x + 0.5 - size / 2.0, y + 0.5 - size / 2.0);
                int c = colors[((x * 2 < size ? 0 : 1) + (y * 2 < size ? 0 : 2)) % colors.length];
                px[i] = c & 0xFFFFFF | (int) (255 * Math.max(0, Math.min(1, size / 2.0 - far))) << 24;
            }
        }
        return px;
    }

    private static void logos() {
        Art four = new Art(disc(96, 0xFFEA4335, 0xFFFBBC05, 0xFF34A853, 0xFF4285F4), 96, 96), one = new Art(disc(96, 0xFFEA4335), 96, 96);
        check("a round logo has no background", four.clear && one.clear && !new Art(flat(96, 96, 0xFFEA4335), 96, 96).clear);
        check("a logo with many colours glows in none of them", four.accent == Art.NEUTRAL);
        check("a red logo glows red", (one.accent >> 16 & 255) > 180 && (one.accent & 255) < 120);
        readable("round logo", four);

        // a black and white edge, eight times as large: plain scaling needs many pixels to get from one to the other
        int[] step = flat(24, 24, 0xFF000000), flat = Art.enlarge(flat(24, 24, 0xFF3366CC), 24, 24, 192, 192, NONE);
        for (int i = 0; i < step.length; i++) if (i % 24 > 11) step[i] = 0xFFFFFFFF;
        int[] sharp = Art.enlarge(step, 24, 24, 192, 192, NONE), soft = Art.resize(step, 24, 24, 192, 192);
        int greys = 0, blurred = 0, off = 0;
        for (int x = 0; x < 192; x++) {
            int a = sharp[96 * 192 + x] & 255, b = soft[96 * 192 + x] & 255;
            if (a > 12 && a < 243) greys++;
            if (b > 12 && b < 243) blurred++;
        }
        for (int c : flat) off = Math.max(off, apart(c, 0xFF3366CC));
        check("an enlarged edge stays sharp: " + greys + " pixels instead of " + blurred, greys <= 4 && greys < blurred);
        check("one colour stays that colour", off <= 1);

        // the edge of a slanted letter, as a small icon has it: enlarged, it should be a straight line again
        for (float lean : new float[]{0.15f, 0.36f, 0.7f, 1}) {
            int[] small = new int[48 * 48];
            for (int i = 0; i < small.length; i++) {
                int in = 0;
                for (int k = 0; k < 64; k++) if (i % 48 + (k % 8 + 0.5f) / 8 < 8 + (i / 48 + (k / 8 + 0.5f) / 8) * lean) in++;
                small[i] = 0xFF000000 | in * 255 / 64 * 0x010101;
            }
            int[] large = Art.enlarge(small, 48, 48, 192, 192, NONE);
            double worst = 0;
            for (int y = 40; y < 152; y++) {
                double white = 0;
                for (int x = 0; x < 192; x++) white += (large[y * 192 + x] & 255) / 255.0;
                worst = Math.max(worst, Math.abs(white - 32 - (y + 0.5) * lean) / Math.hypot(1, lean));       // across the edge
            }
            check("an edge that leans " + lean + " stays straight: " + Math.round(worst * 100) / 100.0, worst < 0.26);
        }

        // white letters on bright blue
        int[] banner = flat(320, 180, 0xFF1080FF);
        for (int y = 70; y < 110; y++) for (int x = 60; x < 260; x++) if (x / 20 % 2 == 0) banner[y * 320 + x] = 0xFFFFFFFF;
        Art a = new Art(banner, 320, 180);
        for (boolean dark : new boolean[]{true, false}) {
            int[] c = a.cover(dark, new Palette(dark).base);
            double most = 0, least = 1;
            for (int y = 170; y < 370; y++) {
                for (int x = 1000; x < 1280; x++) {
                    most = Math.max(most, light(c[y * Art.COVER_W + x]));
                    least = Math.min(least, light(c[y * Art.COVER_W + x]));
                }
            }
            check("a banner's background is calm and its letters are not: " + least + " " + most, dark ? least < 0.12 && most > 0.5 : least < 0.3 && most > 0.5);
        }
    }

    private static final Runnable NONE = new Runnable() {
        @Override
        public void run() {
        }
    };

    private static void posters() {
        for (int c : new int[]{0xFFF4F4F4, 0xFFFFD400, 0xFF101010, 0xFFB01020}) readable("poster " + Integer.toHexString(c), new Art(flat(180, 270, c), 180, 270));
        int[] tile = new Art(flat(200, 300, 0xFFB01020), 200, 300).poster(true, 0xFF1B1D20, 20), odd = new Art(flat(300, 200, 0xFFB01020), 300, 200).poster(true, 0xFF1B1D20, 20);
        int[] badge = new Art(flat(60, 60, 0xFFB01020), 60, 60).badge(true, 20);
        for (int[] t : new int[][]{tile, odd, badge}) check("corners are see-through", t[0] >>> 24 == 0 && t[t.length - 1] >>> 24 == 0);
        check("a poster fills its tile", tile.length == Art.POSTER_W * Art.POSTER_H && apart(tile[Art.POSTER_H / 2 * Art.POSTER_W + Art.POSTER_W / 2], 0xFFB01020) < 14 && apart(tile[(Art.POSTER_H - 12) * Art.POSTER_W + 12], 0xFFB01020) < 30);
        check("a poster lying on its side still makes a tile", odd.length == tile.length);
        check("a website's icon is above its name", badge.length == Art.TILE_W * Art.TILE_H && apart(badge[80 * Art.TILE_W + Art.TILE_W / 2], 0xFFB01020) < 14
                && apart(badge[170 * Art.TILE_W + Art.TILE_W / 2], 0xFFB01020) > 60);
    }

    /** Making a cover takes seconds on the stick, so it has to stop for other work often. */
    private static void pauses() {
        Art[] all = {new Art(flat(320, 180, 0xFF1080FF), 320, 180), new Art(disc(96, 0xFFEA4335), 96, 96), new Art(flat(180, 270, 0xFFB01020), 180, 270), new Art(flat(96, 96, 0xFFB01020), 96, 96)};
        for (final Art a : all) {
            final int[] times = {0};
            final int[] tile = a.tile(true, 0xFF1B1D20, 20);
            int[] plain = a.cover(true, 0xFF0D0E10), paused = a.cover(true, 0xFF0D0E10, new Runnable() {
                @Override
                public void run() {      // a tile can be made in the middle of a cover, of the same app too
                    if (times[0]++ % 15 == 0 && !Arrays.equals(tile, a.tile(true, 0xFF1B1D20, 20))) times[0] = -100000;
                }
            });
            check("a cover pauses " + times[0] + " times and comes out the same", times[0] > 70 && Arrays.equals(plain, paused));
        }
        String stopped = "";
        try {
            all[0].cover(true, 0xFF0D0E10, new Runnable() {
                @Override
                public void run() {
                    throw new IllegalStateException("enough");
                }
            });
        } catch (IllegalStateException e) {
            stopped = e.getMessage();
        }
        check("a cover can be given up", stopped.equals("enough"));
    }

    /** The clock and the app's name have to stand out from every cover. 4.5 to 1 is the usual minimum. */
    private static void readable(String name, Art a) {
        for (boolean dark : new boolean[]{true, false}) {
            Palette p = new Palette(dark);
            int[] c = a.cover(dark, p.base);
            check(name + (dark ? " dark" : " light") + " covers the page", c.length == Art.COVER_W * Art.COVER_H);
            check(name + (dark ? " dark" : " light") + " clock " + worst(c, 1290, 60, 1824, 104, p.on), worst(c, 1290, 60, 1824, 104, p.on) >= 4.5);
            check(name + (dark ? " dark" : " light") + " title " + worst(c, 92, 320, 780, 430, p.on), worst(c, 92, 320, 780, 430, p.on) >= 4.5);
            int left = 0;
            for (int y = 0; y < Art.COVER_H; y++) left = Math.max(left, apart(c[y * Art.COVER_W], p.base));
            check(name + (dark ? " dark" : " light") + " has melted away at the left edge: " + left, left < 26);
        }
    }

    private static double worst(int[] c, int x0, int y0, int x1, int y1, int text) {
        double worst = 21, t = light(text);
        for (int y = y0 * Art.COVER_H / 1080; y < y1 * Art.COVER_H / 1080; y++) {
            for (int x = x0 * Art.COVER_W / 1920; x < x1 * Art.COVER_W / 1920; x++) {
                double b = light(c[y * Art.COVER_W + x]);
                worst = Math.min(worst, (Math.max(t, b) + 0.05) / (Math.min(t, b) + 0.05));
            }
        }
        return Math.round(worst * 10) / 10.0;
    }

    private static double light(int c) {
        double sum = 0;
        double[] weight = {0.0722, 0.7152, 0.2126};
        for (int i = 0; i < 3; i++) {
            double v = (c >> 8 * i & 255) / 255.0;
            sum += weight[i] * (v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return sum;
    }

    private static int apart(int a, int b) {
        int d = 0;
        for (int s = 0; s <= 16; s += 8) d = Math.max(d, Math.abs((a >> s & 255) - (b >> s & 255)));
        return d;
    }

    /** A device where everything works and nothing happens. */
    private static class Quiet implements Host {
        final List<String> log = new ArrayList<>();
        boolean slow;     // pictures are still loading
        boolean rounds;   // letters have whole widths, as on Android

        @Override
        public long now() {
            return NOW;
        }

        @Override
        public String clock() {
            return "12:42 PM";
        }

        @Override
        public String date() {
            return "Wednesday, September 30";
        }

        @Override
        public float measure(String s, float size, int face) {
            if (rounds) return s.length() * (float) Math.ceil(size * 0.56f);
            return (float) Preview.fonts[face].deriveFont(size).getStringBounds(s, Preview.METRICS).getWidth();
        }

        @Override
        public void redraw() {
        }

        @Override
        public Object tile(Item a) {
            return slow || a instanceof Mark && a.code == 0 ? null : a;
        }

        @Override
        public Object cover(Item a) {
            return slow ? null : a instanceof Mark && a.code == 0 ? "page" : a;
        }

        @Override
        public Object thumb(Mark movie) {
            return slow ? null : movie;
        }

        @Override
        public void findMovies(String words) {
            log.add("find " + words);
        }

        @Override
        public void keep(List<Mark> marks) {
            log.add("keep " + marks.size());
        }

        @Override
        public void open(Mark m, String browser) {
            log.add("open " + m.id + (browser.isEmpty() ? "" : " in " + browser));
        }

        @Override
        public void web() {
            log.add("web");
        }

        @Override
        public Object page(int accent) {
            return slow ? null : "page";
        }

        @Override
        public List<App> mostUsed(List<App> apps, int n) {
            return new ArrayList<>();
        }

        @Override
        public void open(App a) {
            log.add("open " + a.pkg);
        }

        @Override
        public void info(App a) {
            log.add("info " + a.pkg);
        }

        @Override
        public void settings() {
            log.add("settings");
        }

        @Override
        public void amazonHome() {
            log.add("amazon");
        }

        @Override
        public void searchIn(App a, String query) {
            log.add("search " + a.pkg + " " + query);
        }

        @Override
        public void searchStore(String query) {
            log.add("store " + query);
        }

        @Override
        public void setDark(boolean dark) {
        }

        @Override
        public void setHidden(App a, boolean on) {
        }

        @Override
        public void setLive(App a, boolean on) {
        }
    }
}
