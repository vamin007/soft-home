package dev.softhome;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A bookmark: a movie or show with the app it is watched in, or a website. */
final class Mark extends Item {
    private static final String PRIVATE = "incognito";

    String id = "";
    boolean movie;
    String about = "";       // "2008 film by Christopher Nolan"
    String pkg = "";         // the app a movie is watched in
    String link = "";        // the page to open. A movie without one is searched for, or its app just opens
    String picture = "";     // where its poster comes from
    String entry = "";       // its number on Wikidata, which knows its page in some apps
    boolean todo;            // something is still to be looked up: its picture, its name or its page

    @Override
    String key() {
        return id;
    }

    /** A private tab in Chrome. It has no address: Chrome doesn't let other apps choose one. */
    static Mark incognito() {
        Mark m = new Mark();
        m.id = PRIVATE;
        m.label = "Incognito";
        return m;
    }

    boolean secret() {
        return id.equals(PRIVATE);
    }

    static String text(List<Mark> marks) {
        JSONArray all = new JSONArray();
        try {
            for (Mark m : marks) {
                all.put(new JSONObject().put("id", m.id).put("movie", m.movie).put("label", m.label).put("about", m.about)
                        .put("pkg", m.pkg).put("link", m.link).put("picture", m.picture).put("entry", m.entry).put("code", m.code)
                        .put("todo", m.todo));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return all.toString();
    }

    /** Reads what text() wrote. A bookmark that can't be read is left out, and the others stay. */
    static List<Mark> read(String text) {
        List<Mark> out = new ArrayList<>();
        JSONArray all;
        try {
            all = new JSONArray(text);
        } catch (JSONException e) {
            return out;
        }
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null || o.optString("id").isEmpty() || o.optString("label").isEmpty()) continue;
            Mark m = new Mark();
            m.id = o.optString("id");
            m.movie = o.optBoolean("movie");
            m.label = o.optString("label");
            m.about = o.optString("about");
            m.pkg = o.optString("pkg");
            m.link = o.optString("link");
            m.picture = o.optString("picture");
            m.entry = o.optString("entry");
            m.code = o.optInt("code");
            m.todo = o.optBoolean("todo");
            out.add(m);
        }
        return out;
    }
}
