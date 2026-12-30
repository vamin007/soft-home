package dev.softhome;

/** An app on the stick, and what Soft Home knows about it. */
final class App extends Item {
    String pkg;
    String version = "";
    String about = "";
    boolean hidden;
    boolean live;          // shown under Live TV
    boolean searchable;
    long opened;           // when Soft Home last saw it come to the front, 0 if it hasn't
    long before;           // the same from Android's record, whose times can't be trusted (see Store.arrived)

    @Override
    String key() {
        return pkg;
    }
}
