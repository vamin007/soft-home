package dev.softhome;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Posters of shows, from TVmaze. Wikipedia has posters of films, but of a show it has the logo at best. */
final class Maze {
    private static final Pattern SHOW = Pattern.compile("\\b(tv|television|series|miniseries|sitcom|show|program|programme|anime|telenovela|soap)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d\\d\\b");

    private Maze() {
    }

    /** True if this is a show and not a film, going by its description. */
    static boolean show(Mark m) {
        return SHOW.matcher(m.about).find() && !m.about.toLowerCase(Locale.US).contains("film");
    }

    static String search(String name) {
        return "https://api.tvmaze.com/search/shows?q=" + Links.encode(name);
    }

    /**
     * The small and the large poster of the show with this name, or null. Several shows can share a name,
     * such as The Office, so the one that began in the year the description mentions goes first.
     */
    static String[] posters(String json, Mark m) throws JSONException {
        Matcher year = YEAR.matcher(m.about);
        int began = year.find() ? Integer.parseInt(year.group()) : 0;
        String[] best = null;
        JSONArray all = new JSONArray(json);
        for (int i = 0; i < all.length(); i++) {
            JSONObject s = all.getJSONObject(i).getJSONObject("show"), picture = s.optJSONObject("image");
            if (picture == null || !Wiki.same(s.optString("name"), m.label)) continue;
            String[] here = {picture.optString("medium"), picture.optString("original")};
            if (!here[0].startsWith("https://static.tvmaze.com/")) continue;
            if (!here[1].startsWith("https://static.tvmaze.com/")) here[1] = here[0];
            Matcher first = YEAR.matcher(s.optString("premiered"));
            if (began == 0 || first.find() && Math.abs(Integer.parseInt(first.group()) - began) < 2) return here;
            if (best == null) best = here;
        }
        return best;
    }
}
