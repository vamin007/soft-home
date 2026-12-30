package dev.softhome;

import java.util.Locale;

/** What to hide and what counts as live TV, until the user says otherwise. */
final class Rules {
    private Rules() {
    }

    /** Amazon's and Android's own tools, except the ones people open on purpose. */
    static boolean clutter(String pkg) {
        if (pkg.equals("com.android.providers.downloads.ui")) return true;
        return pkg.startsWith("com.amazon.")
                && !pkg.equals("com.amazon.venezia")
                && !pkg.startsWith("com.amazon.avod")
                && !pkg.startsWith("com.amazon.firebat")
                && !pkg.startsWith("com.amazon.cloud9")
                && !pkg.startsWith("com.amazon.firetv.youtube");
    }

    /** What stays off the list of apps: those tools, and the part of Prime Video that plays things. */
    static boolean hide(String pkg, String label) {
        return clutter(pkg) || label.equals("FireTV Player");
    }

    /** Amazon's and Android's own screens, such as settings pages. Chrome only sounds like one of them. */
    static boolean system(String pkg) {
        return clutter(pkg) || pkg.startsWith("com.android.") && !pkg.equals(Links.CHROME);
    }

    static boolean liveTv(String pkg, String label) {
        String name = " " + label.toLowerCase(Locale.US) + " ";
        for (String word : new String[]{"live tv", "youtube tv", "pluto", "sling", "philo", "fubo", "directv", "xfinity",
                "spectrum tv", "frndly", "haystack", "newson", "iptv", "tivimate", " news ", "tubi", "tv plus", "local now",
                "stirr", "xumo", "plex"}) {
            if (name.contains(word)) return true;
        }
        return pkg.contains("youtube.tvunplugged") || pkg.contains("firetv.youtube.tv");
    }
}
