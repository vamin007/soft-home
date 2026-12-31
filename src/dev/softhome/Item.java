package dev.softhome;

/** Something with a tile and a cover: an app, a bookmark, or the browser. */
abstract class Item {
    String label = "";
    int code;                    // goes up when its artwork changes
    int accent = Art.NEUTRAL;

    /** Tells it apart from everything else, and names its pictures. */
    abstract String key();
}
