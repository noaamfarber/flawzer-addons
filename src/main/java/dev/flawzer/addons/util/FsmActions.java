package dev.flawzer.addons.util;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Whether FSM swapped the held slot, used an item or clicked for you since the last server tick ended (the last
 * client_tick_end the client sent). Every feature that does one of those calls {@link #mark()} right where it does it,
 * so the Packet Safety HUD can tell FSM's ticks from yours. Bookkeeping only: it sends nothing.
 */
public final class FsmActions {
    private static final AtomicBoolean ACTED = new AtomicBoolean();

    private FsmActions() {
    }

    /** FSM is acting now: what it sends goes out before this tick's client_tick_end. */
    public static void mark() {
        ACTED.set(true);
    }

    /** At a client_tick_end: whether FSM acted in the server tick that just ended, and start the next one clean. */
    public static boolean takeActed() {
        return ACTED.getAndSet(false);
    }
}
