package dev.softhome;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.View;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The apps on this stick, what Soft Home remembers about them, and everything the screen can ask for. */
final class Store implements Host {
    private static final String[] DOORS = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};
    private static final String APPSTORE = "com.amazon.venezia";
    private static Store one;

    final Context ctx;
    final Ui ui;
    /** The screens showing Soft Home. While the overlay is up, the one under it doesn't draw. */
    final Set<View> views = new HashSet<>();
    boolean covered;

    private final SharedPreferences prefs;
    private final Pictures pictures;
    private final Web web;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String known = "";                           // the app list as last saved
    private List<String> front;                          // the front row, best first
    private Map<String, Double> usage;                   // points from Android's records, null until read
    private Map<String, Long> seen = new HashMap<>();    // when each app was last in front
    private boolean reading;

    private final Runnable calm = new Runnable() {
        @Override
        public void run() {
            calm();
        }
    };

    static Store get(Context c) {
        if (one == null) one = new Store(c.getApplicationContext());
        return one;
    }

    private Store(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("home", 0);
        front = new ArrayList<>(Arrays.asList(prefs.getString("front", "").split(" ")));
        DroidPen.fonts(c.getAssets());
        pictures = new Pictures(c, new Runnable() {
            @Override
            public void run() {
                redraw();
            }
        });
        ui = new Ui(this, prefs.getBoolean("dark", true));
        pictures.look(ui.p);
        web = new Web(c, new Web.Answers() {
            @Override
            public void found(String words, List<Mark> list, String problem) {
                ui.found(words, list, problem);
            }

            @Override
            public void filled(Mark m) {
                saveMarks();
                ui.refresh();
            }

            @Override
            public void redraw() {
                Store.this.redraw();
            }
        });
        ui.setMarks(prefs.contains("marks") ? Mark.read(prefs.getString("marks", "")) : new ArrayList<>(Arrays.asList(Mark.incognito())));
        List<App> saved = saved(prefs.getString("apps", "[]"));
        if (!saved.isEmpty()) show(saved);

        IntentFilter apps = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        apps.addAction(Intent.ACTION_PACKAGE_REMOVED);
        apps.addAction(Intent.ACTION_PACKAGE_CHANGED);
        apps.addDataScheme("package");
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                scan();
            }
        }, apps);
        // Tests on the stick count as use. This takes them back, and only adb is allowed to send it:
        // am broadcast -a dev.softhome.FORGET --es pkg com.android.chrome [--ef keep 1.5]
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                forget(i.getStringExtra("pkg"), i.getFloatExtra("keep", 0));
            }
        }, new IntentFilter("dev.softhome.FORGET"), "android.permission.DUMP", null);
        IntentFilter time = new IntentFilter(Intent.ACTION_TIME_TICK);
        time.addAction(Intent.ACTION_TIME_CHANGED);
        time.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                redraw();
            }
        }, time);
        scan();
        look();
    }

    // ---- the app list

    private void show(List<App> apps) {
        Set<String> hidden = set("hidden"), shown = set("shown"), live = set("live"), notLive = set("notlive");
        for (App a : apps) {
            a.hidden = hidden.contains(a.pkg) || !shown.contains(a.pkg) && Rules.hide(a.pkg, a.label);
            a.live = live.contains(a.pkg) || !notLive.contains(a.pkg) && Rules.liveTv(a.pkg, a.label);
            dates(a);
        }
        known = text(apps);
        ui.setApps(apps);
        prepare();
    }

    private void prepare() {
        List<Item> shown = new ArrayList<Item>(ui.shown()), all = new ArrayList<Item>(ui.apps);
        shown.add(0, ui.web);
        all.add(ui.web);
        shown.addAll(ui.marks);
        all.addAll(ui.marks);
        pictures.prepare(shown, all);
    }

    /** Looks at what is installed, and updates the page if that has changed. */
    private void scan() {
        new Thread("apps") {
            @Override
            public void run() {
                try {
                    final List<App> now = installed();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            String text = text(now);
                            if (text.equals(known)) return;
                            show(now);
                            prefs.edit().putString("apps", text).apply();
                        }
                    });
                } catch (RuntimeException e) {
                    Log.w("SoftHome", "app list", e);      // the system was busy; the saved list stays up
                }
            }
        }.start();
    }

    private List<App> installed() {
        PackageManager pm = ctx.getPackageManager();
        Set<String> searchable = new HashSet<>();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_SEARCH), 0)) {
            // Paramount+ says it can be searched, but then opens its start page and drops the words
            if (r.activityInfo.exported && !r.activityInfo.packageName.equals("com.cbs.ott")) searchable.add(r.activityInfo.packageName);
        }
        Map<String, App> out = new LinkedHashMap<>();
        for (String door : DOORS) {
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(door), 0)) {
                String pkg = r.activityInfo.packageName;
                if (out.containsKey(pkg) || pkg.equals(ctx.getPackageName())) continue;
                App a = new App();
                a.pkg = pkg;
                a.label = String.valueOf(r.loadLabel(pm)).trim();
                CharSequence about = r.activityInfo.applicationInfo.loadDescription(pm);
                if (about != null) a.about = about.toString().trim();
                a.searchable = searchable.contains(pkg);
                try {
                    PackageInfo i = pm.getPackageInfo(pkg, 0);
                    a.code = i.versionCode;
                    if (i.versionName != null) a.version = i.versionName.split("[ (]")[0];
                } catch (PackageManager.NameNotFoundException e) {
                    continue;                              // it was removed while we were looking
                }
                out.put(pkg, a);
            }
        }
        List<App> list = new ArrayList<>(out.values());
        Collections.sort(list, new Comparator<App>() {
            @Override
            public int compare(App a, App b) {
                int c = a.label.compareToIgnoreCase(b.label);
                return c != 0 ? c : a.pkg.compareTo(b.pkg);
            }
        });
        return list;
    }

    /** The activity an app opens with. */
    static ResolveInfo door(PackageManager pm, String pkg) {
        for (String door : DOORS) {
            List<ResolveInfo> all = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(door).setPackage(pkg), 0);
            if (!all.isEmpty()) return all.get(0);
        }
        throw new IllegalStateException(pkg + " can't be opened");
    }

    // The list is saved so that the page is complete the moment Soft Home starts.

    private static String text(List<App> apps) {
        JSONArray all = new JSONArray();
        try {
            for (App a : apps) {
                all.put(new JSONObject().put("pkg", a.pkg).put("label", a.label).put("version", a.version)
                        .put("about", a.about).put("code", a.code).put("search", a.searchable));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return all.toString();
    }

    private static List<App> saved(String text) {
        List<App> out = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(text);
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                App a = new App();
                a.pkg = o.getString("pkg");
                a.label = o.getString("label");
                a.version = o.getString("version");
                a.about = o.getString("about");
                a.code = o.getInt("code");
                a.searchable = o.getBoolean("search");
                out.add(a);
            }
        } catch (JSONException e) {
            Log.w("SoftHome", "saved list", e);
            out.clear();
        }
        return out;
    }

    // ---- what is used most

    /** Reads Android's own record of what was in front and for how long, and catches up with the web. */
    void look() {
        lookUp();
        if (reading) return;
        reading = true;
        new Thread("usage") {
            @Override
            public void run() {
                final Map<String, Long> last = new HashMap<>();
                Map<String, Double> points = new HashMap<>();
                try {
                    points = Rank.score(history(last), now());
                } catch (RuntimeException e) {
                    Log.w("SoftHome", "usage", e);
                }
                final Map<String, Double> p = points;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        reading = false;
                        usage = p;
                        seen = last;
                        for (App a : ui.apps) dates(a);
                        ui.ranked();
                    }
                });
            }
        }.start();
    }

    private List<List<Rank.Span>> history(Map<String, Long> last) {
        UsageStatsManager m = (UsageStatsManager) ctx.getSystemService("usagestats");
        List<List<Rank.Span>> levels = new ArrayList<>();
        int[] kinds = {UsageStatsManager.INTERVAL_DAILY, UsageStatsManager.INTERVAL_WEEKLY,
                UsageStatsManager.INTERVAL_MONTHLY, UsageStatsManager.INTERVAL_YEARLY};
        for (int kind : kinds) {
            List<Rank.Span> level = new ArrayList<>();
            List<UsageStats> all = m.queryUsageStats(kind, now() - 400 * 86400000L, now());
            if (all != null) {
                for (UsageStats s : all) {
                    String pkg = s.getPackageName();
                    level.add(new Rank.Span(pkg, s.getFirstTimeStamp(), s.getLastTimeStamp(), s.getTotalTimeInForeground() / 60000.0));
                    if (s.getTotalTimeInForeground() > 0 && (!last.containsKey(pkg) || last.get(pkg) < s.getLastTimeUsed())) {
                        last.put(pkg, s.getLastTimeUsed());
                    }
                }
            }
            levels.add(level);
        }
        // The totals say when an app last did anything, even closing. The events say when it was opened,
        // but only go back a few days, so they replace the totals where there are any.
        UsageEvents events = m.queryEvents(now() - 7 * 86400000L, now());
        UsageEvents.Event e = new UsageEvents.Event();
        Set<String> exact = new HashSet<>();
        while (events != null && events.getNextEvent(e)) {
            if (e.getEventType() != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
            String pkg = e.getPackageName();
            if (exact.add(pkg) || last.get(pkg) < e.getTimeStamp()) last.put(pkg, e.getTimeStamp());
        }
        return levels;
    }

    private void dates(App a) {
        Long s = seen.get(a.pkg);
        a.before = s == null ? 0 : prefs.contains("takenat:" + a.pkg) ? 1 : s;       // after forget(): some time, but not when
        a.opened = Math.max(prefs.getLong("opened:" + a.pkg, 0), prefs.getLong("last:" + a.pkg, 0));
    }

    /**
     * An app has come to the front, whoever opened it. Android notes that too, but a stick keeps no time while
     * it is off. It starts with an old time, and once it has the right one, Android moves all its notes forward
     * by the difference: after a day without power, what was opened the day before seems to have been just now.
     */
    void arrived(String pkg) {
        for (App a : ui.apps) {
            if (!a.pkg.equals(pkg)) continue;
            a.opened = Math.max(a.opened, now());
            prefs.edit().putLong("last:" + pkg, a.opened).apply();
        }
    }

    @Override
    public List<App> mostUsed(List<App> apps, int n) {
        Map<String, App> by = new LinkedHashMap<>();
        for (App a : apps) by.put(a.pkg, a);
        if (usage != null && !apps.isEmpty()) {
            Map<String, Double> points = new HashMap<>(usage);
            for (String pkg : by.keySet()) {
                double opens = Rank.opens(prefs.getFloat("opens:" + pkg, 0), prefs.getLong("opened:" + pkg, 0), now());
                if (opens > 0) points.put(pkg, opens * Rank.OPEN + (points.containsKey(pkg) ? points.get(pkg) : 0));
                float taken = prefs.getFloat("taken:" + pkg, 0);
                if (taken != 0) points.put(pkg, Rank.left(points.containsKey(pkg) ? points.get(pkg) : 0, taken, prefs.getLong("takenat:" + pkg, 0), now()));
            }
            front = Rank.front(by.keySet(), points, front, n);
            Log.i("SoftHome", "points " + points);
            prefs.edit().putString("front", TextUtils.join(" ", front)).apply();
        }
        List<App> out = new ArrayList<>();
        for (String pkg : front) if (by.containsKey(pkg) && out.size() < n) out.add(by.get(pkg));
        return out;
    }

    /**
     * Takes an app's points back, down to the ones to keep, and forgets when it was opened. If more is to be
     * kept than Android's record gives, because the rest came from opens, "taken" is negative and adds that.
     */
    private void forget(String pkg, float keep) {
        if (pkg == null || usage == null) return;
        double all = usage.containsKey(pkg) ? usage.get(pkg) : 0;
        prefs.edit().remove("opens:" + pkg).remove("opened:" + pkg).remove("last:" + pkg)
                .putFloat("taken:" + pkg, (float) (all - keep)).putLong("takenat:" + pkg, now()).apply();
        for (App a : ui.apps) dates(a);
        ui.ranked();
    }

    // ---- what is remembered

    private Set<String> set(String name) {
        return new HashSet<>(prefs.getStringSet(name, Collections.<String>emptySet()));
    }

    private void mark(String pkg, boolean on, String yes, String no) {
        Set<String> a = set(on ? yes : no), b = set(on ? no : yes);
        a.add(pkg);
        b.remove(pkg);
        prefs.edit().putStringSet(on ? yes : no, a).putStringSet(on ? no : yes, b).apply();
    }

    @Override
    public void setHidden(App a, boolean on) {
        mark(a.pkg, on, "hidden", "shown");
    }

    @Override
    public void setLive(App a, boolean on) {
        mark(a.pkg, on, "live", "notlive");
    }

    @Override
    public void setDark(boolean dark) {
        prefs.edit().putBoolean("dark", dark).apply();
        pictures.look(ui.p);
        prepare();
    }

    // ---- bookmarks

    @Override
    public void findMovies(String words) {
        web.find(words);
    }

    @Override
    public void keep(List<Mark> marks) {
        saveMarks();
        lookUp();
    }

    private void saveMarks() {
        prefs.edit().putString("marks", Mark.text(ui.marks)).apply();
        prepare();
    }

    /** Fetches what new bookmarks still lack. */
    private void lookUp() {
        for (Mark m : ui.marks) if (m.todo) web.fill(m);
    }

    // ---- opening things

    /**
     * Opens something. For five seconds after the Home button Android makes every app wait with that,
     * and then opens it by itself, so there is nothing to retry.
     */
    private boolean start(Intent i) {
        if (HomeService.live != null) HomeService.live.picked();
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Log.w("SoftHome", "couldn't open " + i, e);
            return false;
        }
    }

    private Intent door(String pkg) {
        PackageManager pm = ctx.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : pm.getLaunchIntentForPackage(pkg);
    }

    private static Intent view(String address) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(address));
    }

    private void say(String s) {
        ui.say(s);
        main.removeCallbacks(calm);
        main.postDelayed(calm, 6500);
    }

    void calm() {
        main.removeCallbacks(calm);
        ui.calm();
    }

    @Override
    public void open(App a) {
        Intent i = door(a.pkg);
        if (i == null || !start(i)) {
            say("Couldn't open " + a.label);
            return;
        }
        long now = now();
        double opens = Rank.opens(prefs.getFloat("opens:" + a.pkg, 0), prefs.getLong("opened:" + a.pkg, 0), now) + 1;
        a.opened = now;
        prefs.edit().putLong("opened:" + a.pkg, now).putFloat("opens:" + a.pkg, (float) opens).apply();
        soon();
    }

    @Override
    public void open(Mark m, String browser) {
        if (m.movie) watch(m);
        else if (m.secret()) secretly();
        else browse(m, browser);
    }

    /** The movie's page in its app if that is known, else a search for it, else just the app. */
    private void watch(Mark m) {
        App a = null;
        for (App one : ui.apps) if (one.pkg.equals(m.pkg)) a = one;
        if (a == null) {
            say("The app for this has been removed");
            return;
        }
        int how = Links.how(a, m);
        Intent i = null;
        if (how == Links.PAGE) i = view(m.link);
        else if (how == Links.SEARCH) i = search(a, m.label);
        // Netflix ignores a page when it is already running, so it starts over.
        if (i != null && how == Links.PAGE && a.pkg.equals("com.netflix.ninja")) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("source", "30");
        if (i == null || !start(i.setPackage(a.pkg))) open(a);
        else soon();
    }

    /** A search in one app. Its screen is named, because most don't declare it as a default, and Android then finds nothing. */
    private Intent search(App a, String words) {
        Intent i = new Intent(Intent.ACTION_SEARCH).setPackage(a.pkg).putExtra("query", words);
        for (ResolveInfo r : ctx.getPackageManager().queryIntentActivities(i, 0)) {
            if (r.activityInfo.exported) return i.setClassName(a.pkg, r.activityInfo.name);
        }
        return i;
    }

    private void browse(Mark m, String browser) {
        // Chrome uses the same tab again for the same app, instead of piling them up
        Intent i = browser.isEmpty() ? view(m.link).setClass(ctx, BrowserActivity.class) : view(m.link).setPackage(browser)
                .addCategory(Intent.CATEGORY_BROWSABLE).putExtra("com.android.browser.application_id", ctx.getPackageName());
        if (start(i)) soon();
        else say("Couldn't open this website");
    }

    @Override
    public void web() {
        if (start(new Intent(ctx, BrowserActivity.class))) soon();
    }

    /** A private tab. Chrome has a door for that, which stays shut until its welcome screen has been answered. */
    private void secretly() {
        if (start(new Intent("org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB").setClassName(Links.CHROME, Links.PRIVATE))) {
            soon();
            return;
        }
        Intent chrome = door(Links.CHROME);
        say(chrome != null && start(chrome) ? "Answer Chrome's welcome screen first, then Incognito works" : "Chrome isn't on this stick");
    }

    /** Something is opening. If nothing comes, the page comes back. */
    private void soon() {
        main.removeCallbacks(calm);
        main.postDelayed(calm, 12000);
    }

    @Override
    public void info(App a) {
        if (!start(new Intent("android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + a.pkg)))) {
            say("Not available on this stick");
        }
    }

    @Override
    public void searchIn(App a, String query) {
        boolean ok = start(search(a, query));
        say(ok ? "Searching " + a.label : a.label + " can't be searched from here");
    }

    @Override
    public void searchStore(String query) {
        // This Fire OS answers a search with Amazon's own search page, and doesn't pass the words on.
        Intent i = query.isEmpty() ? door(APPSTORE) : null;
        if (i == null) i = new Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?s=" + Uri.encode(query.isEmpty() ? "apps" : query)));
        String what = query.isEmpty() ? "the Appstore" : "Amazon's search page";
        say((start(i) ? "Opening " : "Couldn't open ") + what);
    }

    @Override
    public void settings() {
        if (HomeService.live != null) HomeService.live.visit();
        say(start(new Intent("android.settings.SETTINGS")) ? "Opening settings" : "Couldn't open settings");
    }

    @Override
    public void amazonHome() {
        if (HomeService.live != null) HomeService.live.visit();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(Watch.AMAZON);
        say(start(i) ? "Opening Amazon Home" : "Couldn't open Amazon Home");
    }

    // ---- the screen

    /** Something else is in front, so keep only what the next Home press needs. */
    void rest() {
        ui.rest();
        web.rest();
        pictures.rest(ui.first());
    }

    @Override
    public void redraw() {
        if (views != null) for (View v : views) v.invalidate();
    }

    @Override
    public Object tile(Item a) {
        return pictures.tile(a);
    }

    @Override
    public Object cover(Item a) {
        return pictures.cover(a);
    }

    @Override
    public Object thumb(Mark movie) {
        Bitmap b = pictures.tile(movie);              // a saved one has its tile already
        return b != null || movie.code > 0 ? b : web.thumb(movie, ui.p);
    }

    @Override
    public Object page(int accent) {
        return pictures.page(accent);
    }

    @Override
    public float measure(String s, float size, int face) {
        return DroidPen.measure(s, size, face);
    }

    @Override
    public String clock() {
        return DateFormat.getTimeFormat(ctx).format(new Date());
    }

    @Override
    public String date() {
        return DateFormat.format("EEEE, MMMM d", new Date()).toString();
    }

    @Override
    public long now() {
        return System.currentTimeMillis();
    }
}
