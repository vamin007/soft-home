package dev.softhome;

import java.util.List;

/** What the screen needs from the device. */
interface Host {
    long now();

    String clock();

    String date();

    float measure(String s, float size, int face);

    void redraw();

    /** An item's pictures, or null while they load or when it has none. Asking is what starts the loading. */
    Object tile(Item a);

    Object cover(Item a);

    /** A movie's poster in the shape of a tile, or null while it loads or when there is none. */
    Object thumb(Mark movie);

    /** The background for pages that aren't about one app, touched with this colour. */
    Object page(int accent);

    /** The most used of these apps, best first. Shorter than n when few have been used. */
    List<App> mostUsed(List<App> apps, int n);

    void open(App a);

    /** Opens a bookmark. A website opens in this browser app, or in Soft Home's own when that is empty. */
    void open(Mark m, String browser);

    /** Opens Soft Home's browser with nothing in it. */
    void web();

    void info(App a);

    void settings();

    void amazonHome();

    void searchIn(App a, String query);

    void searchStore(String query);

    void setDark(boolean dark);

    void setHidden(App a, boolean on);

    void setLive(App a, boolean on);

    /** Looks for movies and shows with these words in their name. The answer goes to Ui.found. */
    void findMovies(String words);

    /** Saves the bookmarks, and looks up what is still missing from them. */
    void keep(List<Mark> marks);
}
