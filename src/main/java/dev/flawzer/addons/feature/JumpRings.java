package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * Jump rings: circles you place in the world. When you walk out across a ring's edge
 * while on the ground, the mod jumps for you.
 */
public final class JumpRings {
    /** Rings closer than this many blocks get their outline drawn with particles. */
    private static final double DRAW_DISTANCE = 32;
    /** How far above/below the ring's Y you can be and still trigger it. */
    private static final double Y_TOLERANCE = 1.5;

    private static int ticks;

    private JumpRings() {}

    public static class Ring {
        public double x, y, z, radius;

        public Ring() {}

        public Ring(double x, double y, double z, double radius) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
        }

        double horizontalDistance(double px, double pz) {
            double dx = px - x, dz = pz - z;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    public static void tick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        LocalPlayer p = mc.player;
        if (!c.jumpRings || p == null || mc.level == null) return;
        ticks++;

        if (c.showRings && ticks % 5 == 0) drawRings(mc, p);
        if (!p.onGround() || Compat.screen(mc) != null) return;

        Vec3 v = p.getDeltaMovement();
        double nextX = p.getX() + v.x, nextZ = p.getZ() + v.z;

        for (Ring r : c.rings) {
            if (Math.abs(p.getY() - r.y) > Y_TOLERANCE) continue;
            double now = r.horizontalDistance(p.getX(), p.getZ());
            double next = r.horizontalDistance(nextX, nextZ);
            // Inside the ring now, but next tick's movement carries us across the edge.
            if (now < r.radius && next >= r.radius) {
                p.jumpFromGround();
                return;
            }
        }
    }

    private static void drawRings(Minecraft mc, LocalPlayer p) {
        for (Ring r : FlawzerConfig.INSTANCE.rings) {
            if (p.distanceToSqr(r.x, r.y, r.z) > DRAW_DISTANCE * DRAW_DISTANCE) continue;
            int points = Math.max(12, (int) (r.radius * 8));
            for (int i = 0; i < points; i++) {
                double a = Math.PI * 2 * i / points;
                mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                    r.x + Math.cos(a) * r.radius, r.y + 0.1, r.z + Math.sin(a) * r.radius, 0, 0, 0);
            }
        }
    }

    /** Index of the ring whose centre is closest to the player, or -1 if none. */
    public static int nearest(LocalPlayer p) {
        int best = -1;
        double bestDist = Double.MAX_VALUE;
        var rings = FlawzerConfig.INSTANCE.rings;
        for (int i = 0; i < rings.size(); i++) {
            Ring r = rings.get(i);
            double d = p.distanceToSqr(r.x, r.y, r.z);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }
}
