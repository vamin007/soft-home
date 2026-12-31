package dev.softhome;

/** Soft Home's own browser, as a tile on Home. */
final class Browser extends Item {
    Browser() {
        label = "Browse the web";
    }

    @Override
    String key() {
        return "web";
    }
}
