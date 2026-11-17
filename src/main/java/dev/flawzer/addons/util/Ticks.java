package dev.flawzer.addons.util;

/**
 * Client ticks, counted first thing in every START_CLIENT_TICK. Features that swap the held item compare against it to
 * keep the swap, the use and the swap back in different ticks (no 0-tick swaps): what a feature does at the start of a
 * tick, held-slot change included, reaches the server in that tick, before its movement packet.
 */
public final class Ticks {
    private static long now;

    private Ticks() {
    }

    /** First call in START_CLIENT_TICK. */
    public static void advance() {
        now++;
    }

    public static long now() {
        return now;
    }
}
