package dev.flawzer.addons.util;

import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

/**
 * Boxes in the world, drawn with vanilla's gizmos so one call works on every supported version. Call from a client
 * tick: Minecraft collects gizmos made during its tick and draws them every frame until the next.
 */
public final class WorldBoxes {
    public static final int GREEN = 0xFF00FF00;
    public static final int RED = 0xFFFF0000;

    private WorldBoxes() {
    }

    /**
     * Outline in {@code argb}, filled with the same colour at half alpha, hidden behind blocks: kittycat's
     * {@code renderBoxBounds(aabb, color, depthTest = true)}.
     */
    public static void draw(AABB box, int argb) {
        int fill = (argb & 0x00FFFFFF) | 0x80000000;
        Gizmos.cuboid(box, GizmoStyle.strokeAndFill(argb, 2.5f, fill));
    }
}
