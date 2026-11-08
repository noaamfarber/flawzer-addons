package dev.flawzer.addons.compat;

/** Version-independent HUD element: draws text through a sink that each Compat implements. */
@FunctionalInterface
public interface HudText {
    void draw(Sink sink);

    @FunctionalInterface
    interface Sink {
        /** Draws text with shadow. Colour is ARGB, e.g. 0xFFFFFFFF. */
        void text(String s, int x, int y, int color);
    }
}
