package dev.flawzer.addons.feature;

import dev.flawzer.addons.config.FlawzerConfig;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Undo for the P3 rings: every ring command that changes the list (add, edge, bonzo, remove, clear, import) saves a
 * copy of the list first, and {@code /fs ring undo} puts the last copy back. Kept for this game session only, last 50.
 */
public final class RingHistory {
    private static final int MAX = 50;

    private record Entry(String what, List<JumpRings.Ring> rings) {
    }

    private static final Deque<Entry> UNDO = new ArrayDeque<>();

    private RingHistory() {
    }

    /** Call just before changing the ring list; {@code what} is said back on undo ("added a jump ring"). */
    public static void save(String what) {
        UNDO.push(new Entry(what, copy(FlawzerConfig.INSTANCE.rings)));
        while (UNDO.size() > MAX) {
            UNDO.removeLast();
        }
    }

    /** Puts the rings back as they were before the last change; returns what was undone, or null if nothing. */
    public static String undo() {
        Entry e = UNDO.poll();
        if (e == null) {
            return null;
        }
        List<JumpRings.Ring> rings = FlawzerConfig.INSTANCE.rings;
        rings.clear();
        for (JumpRings.Ring r : e.rings()) {
            // Treated as just placed: a ring you stand in does not fire because of the undo, only when you next step in.
            rings.add(r.placedHere());
        }
        FlawzerConfig.save();
        return e.what();
    }

    /** Forgets the last save, for a change that did not happen after all (a bad import). */
    public static void discard() {
        UNDO.poll();
    }

    public static int size() {
        return UNDO.size();
    }

    private static List<JumpRings.Ring> copy(List<JumpRings.Ring> rings) {
        List<JumpRings.Ring> out = new ArrayList<>(rings.size());
        for (JumpRings.Ring r : rings) {
            JumpRings.Ring c = new JumpRings.Ring(r.x, r.y, r.z, r.radius);
            c.type = r.type;
            c.set = r.set;
            c.yaw = r.yaw;
            c.pitch = r.pitch;
            out.add(c);
        }
        return out;
    }
}
