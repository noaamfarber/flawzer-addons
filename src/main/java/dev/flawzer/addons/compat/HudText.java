package dev.flawzer.addons.compat;

/** Version-independent HUD element: draws text (and items) through a sink that each Compat implements. */
@FunctionalInterface
public interface HudText {
    void draw(Sink sink);

    @FunctionalInterface
    interface Sink {
        /** Draws text with shadow. Colour is ARGB, e.g. 0xFFFFFFFF. */
        void text(String s, int x, int y, int color);

        /** Draws an item icon (16x16) with its top-left at x, y. Only draws; a Compat without it draws nothing. */
        default void item(net.minecraft.world.item.ItemStack stack, int x, int y) {
        }

        /** Until {@link #pop()}: drawing at 0, 0 lands at x, y, everything {@code scale} times as big. */
        default void push(float x, float y, float scale) {
        }

        default void pop() {
        }
    }
}
