package dev.softhome;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Web addresses, and what each streaming app can be asked for from outside. */
final class Links {
    /** How a movie opens: as a page of its own, as a search in the app, or by opening the app. */
    static final int OPEN = 0, SEARCH = 1, PAGE = 2;

    static final String CHROME = "com.android.chrome", SILK = "com.amazon.cloud9";
    /** The part of Chrome that opens a private tab for other apps. */
    static final String PRIVATE = "org.chromium.chrome.browser.incognito.IncognitoTabLauncher";

    /** Services whose page numbers Wikidata knows: the app, Wikidata's name for the number, and the address. */
    private static final String[][] PAGES = {
            {"com.netflix.ninja", "P1874", "https://www.netflix.com/title/"},
            {"com.hulu.plus", "P6466", "https://www.hulu.com/movie/"},
            {"com.hulu.plus", "P6467", "https://www.hulu.com/series/"},
            {"com.disney.disneyplus", "P7595", "https://www.disneyplus.com/movies/x/"},
            {"com.disney.disneyplus", "P7596", "https://www.disneyplus.com/series/x/"}};

    /** Well-known sites and their names. They complete what is being typed, and some won't tell their name to a TV. */
    private static final String[] KNOWN = {"youtube.com", "YouTube", "google.com", "Google", "wikipedia.org", "Wikipedia", "espn.com", "ESPN",
            "nfl.com", "NFL", "nba.com", "NBA", "mlb.com", "MLB", "nhl.com", "NHL", "foxsports.com", "FOX Sports", "cnn.com", "CNN",
            "bbc.com", "BBC", "nytimes.com", "The New York Times", "abcnews.com", "ABC News", "weather.com", "Weather",
            "reddit.com", "Reddit", "twitch.tv", "Twitch", "vimeo.com", "Vimeo", "imdb.com", "IMDb", "rottentomatoes.com", "Rotten Tomatoes",
            "letterboxd.com", "Letterboxd", "justwatch.com", "JustWatch", "pluto.tv", "Pluto TV", "tubitv.com", "Tubi",
            "crunchyroll.com", "Crunchyroll", "archive.org", "Internet Archive", "amazon.com", "Amazon", "ebay.com", "eBay",
            "github.com", "GitHub", "netflix.com", "Netflix", "hulu.com", "Hulu", "peacocktv.com", "Peacock", "paramountplus.com", "Paramount+"};

    private static final Pattern HOST = Pattern.compile("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*(:[0-9]{1,5})?");
    private static final Pattern NUMBERS = Pattern.compile("[0-9]{1,3}(\\.[0-9]{1,3}){3}(:[0-9]{1,5})?");
    private static final Pattern IN_TEXT = Pattern.compile("https?://[^\\s\"<>]+", Pattern.CASE_INSENSITIVE);

    private Links() {
    }

    // ---- addresses

    /** The whole address for what someone typed, or null when it isn't one. "espn" becomes https://espn.com. */
    static String address(String typed) {
        String s = typed.trim();
        String scheme = "";
        Matcher m = Pattern.compile("^(https?)://(.*)$", Pattern.CASE_INSENSITIVE).matcher(s);
        if (m.matches()) {
            scheme = m.group(1).toLowerCase(Locale.US);
            s = m.group(2);
        }
        int cut = 0;
        while (cut < s.length() && "/?#".indexOf(s.charAt(cut)) < 0) cut++;
        String host = s.substring(0, cut).toLowerCase(Locale.US), rest = s.substring(cut);
        if (!HOST.matcher(host).matches() || rest.indexOf(' ') >= 0) return null;
        boolean numbers = NUMBERS.matcher(host).matches();
        if (host.indexOf('.') < 0 && host.indexOf(':') < 0) host += ".com";
        if (scheme.isEmpty()) scheme = numbers ? "http" : "https";      // a server at home rarely has a certificate
        return scheme + "://" + host + rest;
    }

    /** What someone typed in the browser: an address, or else words to search the web for. */
    static String wanted(String typed, String search) {
        String s = typed.trim();
        boolean looks = s.contains("://") || s.indexOf('.') > 0 && s.indexOf('.') < s.length() - 1 && s.indexOf(' ') < 0;
        String a = looks ? address(s) : null;
        return a != null ? a : search + encode(s);
    }

    /** An address as people say it. */
    static String shown(String address) {
        String s = address.replaceFirst("^https?://", "").replaceFirst("^www\\.", "");
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    static String host(String address) {
        String s = shown(address);
        for (int i = 0; i < s.length(); i++) if ("/?#:".indexOf(s.charAt(i)) >= 0) return s.substring(0, i);
        return s;
    }

    /** The first address in a text someone shared, or null. */
    static String inText(String text) {
        Matcher m = IN_TEXT.matcher(text == null ? "" : text);
        return m.find() ? m.group().replaceFirst("[.,;:!?)\\]]+$", "") : null;
    }

    /** Well-known sites that start with what has been typed so far. */
    static List<String> guesses(String typed) {
        List<String> out = new ArrayList<>();
        String s = typed.trim().toLowerCase(Locale.US);
        for (int i = 0; i < KNOWN.length && !s.isEmpty(); i += 2) if (KNOWN[i].startsWith(s) && !KNOWN[i].equals(s)) out.add(KNOWN[i]);
        return out;
    }

    /** The name of a well-known site, or its address. */
    static String name(String host) {
        for (int i = 0; i < KNOWN.length; i += 2) if (KNOWN[i].equals(host)) return KNOWN[i + 1];
        return host;
    }

    // ---- movies

    /** Apps that show movies: not the browsers, and not the Appstore. */
    static boolean watchable(App a) {
        return !a.pkg.equals(CHROME) && !a.pkg.equals(SILK) && !a.pkg.equals("com.amazon.venezia") && !Rules.clutter(a.pkg);
    }

    static int how(App a, Mark m) {
        return !m.link.isEmpty() ? PAGE : a.searchable ? SEARCH : OPEN;
    }

    /** The numbers to ask Wikidata for, to find a movie's page in this app. */
    static List<String> properties(String pkg) {
        List<String> out = new ArrayList<>();
        for (String[] p : PAGES) if (p[0].equals(pkg)) out.add(p[1]);
        return out;
    }

    /** That page's address, or nothing. */
    static String page(String pkg, String property, String number) {
        if (!number.matches("[A-Za-z0-9-]+")) return "";
        for (String[] p : PAGES) if (p[0].equals(pkg) && p[1].equals(property)) return p[2] + number;
        return "";
    }

    static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
