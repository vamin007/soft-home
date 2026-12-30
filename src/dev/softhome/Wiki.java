package dev.softhome;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Movies and shows. Wikipedia finds them by name and has their posters, and Wikidata knows the page some of
 * them have in streaming apps. This class writes the questions and reads the answers; Net does the asking.
 */
final class Wiki {
    /** Six results fit beside the keyboard. */
    static final int SHOWN = 6;

    /** Wikipedia gives this many at once with their pictures. */
    static final int MOST = 50;

    private static final List<String> LITTLE = Arrays.asList("the", "a", "an", "and");

    private Wiki() {
    }

    /**
     * The question for what has been typed so far, or null if there is nothing to ask. The answer has many
     * more than fit on the page, the best known first, so it can be narrowed down here while someone types
     * on. That is quicker, and an app that leaves no address to write to may ask only ten things a minute.
     */
    static String search(String typed, boolean ranked) {
        StringBuilder q = new StringBuilder();
        String[] words = typed.trim().split("[^\\p{L}\\p{N}]+");
        for (int i = 0; i < words.length; i++) {
            if (words[i].isEmpty()) continue;
            q.append("intitle:").append(words[i]).append(i == words.length - 1 ? "* " : " ");      // the last word may not be finished
        }
        if (q.length() == 0) return null;
        return "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&generator=search&gsrlimit=" + MOST
                + (ranked ? "&gsrqiprofile=popular_inclinks_pv" : "")
                + "&gsrsearch=" + Links.encode(q + "hastemplate:\"Infobox film|Infobox television\"")
                + "&prop=pageimages%7Cdescription%7Cpageprops&piprop=thumbnail&pithumbsize=330&pilicense=any&pilimit=" + MOST + "&ppprop=wikibase_item";
    }

    /** Everything in an answer, in Wikipedia's order. */
    static List<Mark> found(String json) throws IOException, JSONException {
        List<Mark> out = new ArrayList<>();
        JSONObject query = read(json).optJSONObject("query");
        JSONArray pages = query == null ? null : query.optJSONArray("pages");
        if (pages == null) return out;
        List<JSONObject> order = new ArrayList<>();
        for (int i = 0; i < pages.length(); i++) order.add(pages.getJSONObject(i));
        Collections.sort(order, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return a.optInt("index") - b.optInt("index");
            }
        });
        for (JSONObject p : order) {
            if (p.getString("title").startsWith("List of ")) continue;
            Mark m = new Mark();
            m.movie = true;
            m.id = "found " + p.getString("title");
            m.label = p.getString("title").replaceFirst(" \\([^()]*(film|series|show|movie|programme|program)\\)$", "");
            m.about = p.optString("description");
            JSONObject picture = p.optJSONObject("thumbnail"), props = p.optJSONObject("pageprops");
            if (picture != null && picture.optString("source").startsWith("https://upload.wikimedia.org/")) m.picture = picture.optString("source");
            if (props != null) m.entry = props.optString("wikibase_item");
            out.add(m);
        }
        return out;
    }

    /**
     * The best of an answer for what is typed: the ones called exactly that, then the ones that begin with it,
     * then the ones with every word in them, and among equals the better known. If the question was for exactly
     * these words, Wikipedia knows the rest by them too, such as Star Wars by A New Hope.
     */
    static List<Mark> pick(List<Mark> from, String typed, boolean exactly) {
        List<String> want = words(typed, false);
        boolean little = want.isEmpty();
        if (little) want = words(typed, true);
        List<List<Mark>> ranks = new ArrayList<>();
        for (int i = 0; i < 4; i++) ranks.add(new ArrayList<Mark>());
        for (Mark m : from) ranks.get(rank(words(m.label, little), want, m.about)).add(m);
        if (!exactly || typed.trim().length() < 4) ranks.get(3).clear();
        List<Mark> out = new ArrayList<>();
        for (List<Mark> rank : ranks) out.addAll(rank);
        return out.size() > SHOWN ? out.subList(0, SHOWN) : out;
    }

    /** True if two names only differ in accents, signs and little words. */
    static boolean same(String a, String b) {
        return words(a, false).equals(words(b, false));
    }

    private static int rank(List<String> name, List<String> want, String about) {
        if (want.isEmpty()) return 3;
        if (name.equals(want)) return 0;
        int last = want.size() - 1;
        if (name.size() > last && name.subList(0, last).equals(want.subList(0, last)) && name.get(last).startsWith(want.get(last))) return 1;
        for (String w : want) {
            boolean has = Character.isDigit(w.charAt(0)) && about.contains(w);      // a year is in the description
            for (String n : name) has |= n.startsWith(w);
            if (!has) return 3;
        }
        return 2;
    }

    /** A name's words the way people type them: no accents or apostrophes, and little words only if asked for. */
    private static List<String> words(String name, boolean little) {
        List<String> out = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD) + " ";      // takes accents off their letters
        for (int i = 0; i < plain.length(); i++) {
            char c = plain.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                word.append(Character.toLowerCase(c));
            } else if ("'’‘`".indexOf(c) < 0 && Character.getType(c) != Character.NON_SPACING_MARK) {
                if (word.length() > 0 && (little || !LITTLE.contains(word.toString()))) out.add(word.toString());
                word.setLength(0);
            }
        }
        return out;
    }

    /** An answer can also be that something went wrong. Usually it is only busy. */
    private static JSONObject read(String json) throws IOException, JSONException {
        JSONObject all = new JSONObject(json), wrong = all.optJSONObject("error");
        if (wrong == null) return all;
        String code = wrong.optString("code");
        if (code.startsWith("bad") || code.startsWith("no") || code.startsWith("unknown")) throw new Net.Refused(code);
        throw new Net.Busy(3);
    }

    /** The question for one of a movie's numbers. */
    static String claim(String entry, String property) {
        return "https://www.wikidata.org/w/api.php?action=wbgetclaims&entity=" + entry + "&property=" + property + "&format=json&formatversion=2";
    }

    /** The number itself, or nothing. */
    static String value(String json) throws IOException, JSONException {
        JSONObject claims = read(json).optJSONObject("claims");
        String out = "";
        if (claims == null || claims.names() == null) return out;
        JSONArray all = claims.getJSONArray(claims.names().getString(0));
        for (int i = 0; i < all.length(); i++) {
            JSONObject c = all.getJSONObject(i), data = c.getJSONObject("mainsnak").optJSONObject("datavalue");
            if (data == null || c.optString("rank").equals("deprecated")) continue;
            if (c.optString("rank").equals("preferred")) return data.optString("value");
            if (out.isEmpty()) out = data.optString("value");
        }
        return out;
    }
}
