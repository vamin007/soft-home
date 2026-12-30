package dev.softhome;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a website's name and the addresses of its icons from its page. */
final class Site {
    private static final Pattern TAG = Pattern.compile("<(meta|link)\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern PART = Pattern.compile("([a-zA-Z:-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))");
    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** What sites put between the parts of a title. */
    private static final String BREAK = "\\s+[-–—|·•:]\\s+|:\\s+";

    private Site() {
    }

    private static List<Map<String, String>> tags(String html, String which) {
        List<Map<String, String>> out = new ArrayList<>();
        Matcher m = TAG.matcher(html);
        while (m.find()) {
            if (!m.group(1).equalsIgnoreCase(which)) continue;
            Map<String, String> parts = new HashMap<>();
            Matcher p = PART.matcher(m.group(2));
            while (p.find()) {
                String v = p.group(3) != null ? p.group(3) : p.group(4) != null ? p.group(4) : p.group(5);
                parts.put(p.group(1).toLowerCase(Locale.US), v);
            }
            out.add(parts);
        }
        return out;
    }

    private static String get(Map<String, String> parts, String name) {
        String v = parts.get(name);
        return v == null ? "" : v;
    }

    /**
     * What to call a bookmark for this address: the site's own name, or for a page inside it the page's
     * title. When neither can be told it is the address.
     */
    static String name(String html, String address) {
        String host = Links.host(address), site = Links.name(host);
        if (site.equals(host)) site = own(html, host);
        if (Links.shown(address).indexOf('/') < 0) return site;
        Matcher m = TITLE.matcher(html);
        String first = m.find() ? plain(m.group(1)).split(BREAK)[0].trim() : "";
        return fits(first) && !first.equalsIgnoreCase(host) ? first : site;
    }

    private static String own(String html, String host) {
        for (String key : new String[]{"og:site_name", "application-name", "apple-mobile-web-app-title"}) {
            for (Map<String, String> t : tags(html, "meta")) {
                if (!key.equalsIgnoreCase(get(t, "property")) && !key.equalsIgnoreCase(get(t, "name"))) continue;
                String s = plain(get(t, "content"));
                if (fits(s)) return s;
            }
        }
        Matcher m = TITLE.matcher(html);
        if (!m.find()) return host;
        String core = letters(host.contains(".") ? host.substring(0, host.lastIndexOf('.')) : host), first = "";
        for (String part : plain(m.group(1)).split(BREAK)) {
            part = part.trim();
            if (part.equalsIgnoreCase(host)) {
                host = part;                                     // the address says nothing new, but "NFL.com" reads better
                continue;
            }
            if (first.isEmpty()) first = part;
            if (fits(part) && !letters(part).isEmpty() && (core.contains(letters(part)) || letters(part).contains(core))) return part;
        }
        return fits(first) ? first : host;
    }

    private static boolean fits(String s) {
        return !s.isEmpty() && s.length() <= 28;
    }

    private static String letters(String s) {
        return s.toLowerCase(Locale.US).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** Text without tags, spare spaces and written-out signs. */
    static String plain(String s) {
        String[][] signs = {{"&quot;", "\""}, {"&apos;", "'"}, {"&lt;", "<"}, {"&gt;", ">"}, {"&nbsp;", " "}, {"&ndash;", "–"}, {"&mdash;", "—"},
                {"&middot;", "·"}, {"&raquo;", "»"}, {"&laquo;", "«"}, {"&reg;", "®"}, {"&trade;", "™"}};
        for (String[] e : signs) s = s.replace(e[0], e[1]);
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]{1,6});").matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            int c = 0;
            try {
                c = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            } catch (NumberFormatException e) {
                // not a number after all
            }
            m.appendReplacement(out, Matcher.quoteReplacement(Character.isValidCodePoint(c) && c >= 32 ? new String(Character.toChars(c)) : ""));
        }
        return m.appendTail(out).toString().replace("&amp;", "&").replaceAll("\\s+", " ").trim();
    }

    /** Where its icon may be, the best first: made for a phone's home screen, then large, then guesses, then small. */
    static List<String> icons(String html, String page) {
        List<String> touch = new ArrayList<>(), large = new ArrayList<>(), small = new ArrayList<>();
        final Map<String, Integer> sizes = new HashMap<>();
        for (Map<String, String> t : tags(html, "link")) {
            String rel = " " + get(t, "rel").toLowerCase(Locale.US) + " ", href = plain(get(t, "href"));
            boolean phone = rel.contains(" apple-touch-icon");
            if (!phone && !rel.contains(" icon ") || href.isEmpty() || href.startsWith("data:")) continue;
            if (href.toLowerCase(Locale.US).matches(".*\\.svg([?#].*)?") || get(t, "type").contains("svg")) continue;
            String at = join(page, href);
            if (at == null) continue;
            String sized = get(t, "sizes").isEmpty() ? href.substring(href.lastIndexOf('/') + 1) : get(t, "sizes");
            Matcher m = Pattern.compile("(\\d+)x\\d+", Pattern.CASE_INSENSITIVE).matcher(sized);
            int size = 0;
            while (m.find()) size = Math.max(size, m.group(1).length() > 5 ? 0 : Integer.parseInt(m.group(1)));
            sizes.put(at, size == 0 && phone ? 180 : size);
            (phone ? touch : size >= 96 ? large : small).add(at);
        }
        Comparator<String> bigger = new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return sizes.get(b) - sizes.get(a);
            }
        };
        Collections.sort(touch, bigger);
        Collections.sort(large, bigger);
        Collections.sort(small, bigger);
        List<String> out = new ArrayList<>(touch);
        out.addAll(large);
        String guess = join(page, "/apple-touch-icon.png"), old = join(page, "/favicon.ico");
        if (guess != null && !out.contains(guess)) out.add(guess);
        for (String s : small) if (!out.contains(s) && !s.equals(old)) out.add(s);
        if (old != null) out.add(old);
        return out;
    }

    private static String join(String page, String href) {
        try {
            String s = new URI(page).resolve(href.replace(" ", "%20")).toString();
            return s.startsWith("http://") || s.startsWith("https://") ? s : null;
        } catch (Exception e) {
            return null;       // not an address
        }
    }
}
