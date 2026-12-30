package dev.softhome;

/**
 * Follows the system log to tell what came to the front, and whether that was the Home button.
 *
 * On this firmware Fire TV settings are part of Amazon's home screen, so opening them looks much like
 * a Home press. The difference: the Home button starts Amazon's screen as the system (uid 1000), and
 * settings go through SettingsActivity first. While someone is visiting settings, Amazon's screen
 * coming to the front is them going back a page, and Soft Home stays out of the way.
 */
final class Watch {
    static final int NOTHING = 0, HOME = 1, FRONT = 2, VISIT = 3;
    static final String AMAZON = "com.amazon.tv.launcher";

    /** What came to the front, when line() returns FRONT. */
    String front;
    private volatile boolean visiting;

    int line(String l) {
        if (l.contains("START u")) {
            if (!l.contains("cmp=" + AMAZON + "/")) return NOTHING;
            if (l.contains("SettingsActivity")) {
                visiting = true;
                return VISIT;
            }
            if (!l.contains("android.intent.category.HOME")) {
                // Another app asks for one of the pages in Amazon's screen, as the Appstore does for a search.
                if (!l.contains("HomeActivity")) return NOTHING;
                visiting = true;
                return VISIT;
            }
            if (l.contains("from uid 1000 ")) visiting = false;
            return visiting ? VISIT : HOME;
        }
        if (l.contains("am_new_intent")) return !amazonHome(component(l)) ? NOTHING : visiting ? VISIT : HOME;
        // an app that has to be started first is logged as restarted, not resumed
        if (!l.contains("am_resume_activity") && !l.contains("am_restart_activity")) return NOTHING;
        String c = component(l);
        if (c == null) return NOTHING;
        if (amazonHome(c) && visiting) return VISIT;
        if (!Rules.system(c.substring(0, c.indexOf('/')))) visiting = false;      // settings pages are system apps
        front = c;
        return FRONT;
    }

    /** Someone chose to see Amazon's own screen. It keeps the front until they press Home or open an app. */
    void visit() {
        visiting = true;
    }

    static boolean amazonHome(String component) {
        return component != null && component.startsWith(AMAZON + "/") && component.contains("HomeActivity");
    }

    /** The package/activity in an event line such as "am_resume_activity: [0,123,45,pkg/.Activity]". */
    static String component(String l) {
        int open = l.lastIndexOf('['), close = l.lastIndexOf(']');
        if (open < 0 || close < open) return null;
        for (String part : l.substring(open + 1, close).split(",")) {
            if (part.indexOf('/') > 0) return part.trim();
        }
        return null;
    }
}
