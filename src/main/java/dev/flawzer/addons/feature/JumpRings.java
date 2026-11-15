package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;

public final class JumpRings {
    public static final String JUMP = "jump";
    public static final String BONZO = "bonzo";
    private static final double DRAW_DISTANCE = 32.0;
    private static final double Y_TOLERANCE = 1.5;
    private static int ticks;
    /** True while the jump key is held down by us (for one tick), not by the player. */
    private static boolean pressedJump;

    private JumpRings() {
    }

    public static void tick(Minecraft mc) {
        // Let go of a jump we pressed last tick (only if we were the ones holding it).
        if (pressedJump) {
            mc.options.keyJump.setDown(false);
            pressedJump = false;
        }

        FlawzerConfig c = FlawzerConfig.INSTANCE;
        LocalPlayer p = mc.player;
        if (p != null && mc.level != null) {
            ticks++;
            if (c.showRings && ticks % 5 == 0) {
                drawRings(mc, p);
            }

            boolean screenOpen = Compat.screen(mc) != null;
            // Predict next tick's position from how far the player actually moved last tick. getDeltaMovement() is
            // the velocity after friction (about half the real step on the ground), so with it the edge could fall
            // between two checks and the ring was skipped; the real step works at any speed.
            double nextX = p.getX() + (p.getX() - p.xo);
            double nextZ = p.getZ() + (p.getZ() - p.zo);
            boolean jumped = false;

            for (JumpRings.Ring r : c.rings) {
                boolean yOk = Math.abs(p.getY() - r.y) <= 1.5;
                double now = r.horizontalDistance(p.getX(), p.getZ());
                if (r.isBonzo()) {
                    // Start the shot early by however far the player will run while AutoBonzo turns to the aim, so
                    // the staff fires where the ring is at any speed: the faster you go, the earlier it starts.
                    int lead = Math.max(0, c.bonzoTurnTicks) + Math.max(0, c.bonzoEarlyTicks);
                    double aheadX = p.getX() + (p.getX() - p.xo) * lead;
                    double aheadZ = p.getZ() + (p.getZ() - p.zo) * lead;
                    double ahead = r.horizontalDistance(aheadX, aheadZ);
                    boolean in = yOk && (now < r.radius || ahead < r.radius);
                    if (in && !r.inside && c.bonzoRings && !screenOpen) {
                        AutoBonzo.trigger(p, r.yaw, r.pitch);
                    }

                    r.inside = in;
                } else if (!jumped && c.jumpRings && !screenOpen && yOk && p.onGround()) {
                    double next = r.horizontalDistance(nextX, nextZ);
                    if (now < r.radius && next >= r.radius) {
                        jump(mc);
                        jumped = true;
                    }
                }
            }
        }
    }

    /**
     * Jump by holding the jump key for this one tick, rather than setting the player's velocity.
     *
     * <p>Runs at the start of the tick, before the player reads its input, so the jump goes through the normal
     * input path and is sent to the server as a real jump input in the same tick as the movement it causes.
     */
    static void jump(Minecraft mc) {
        if (!mc.options.keyJump.isDown()) {
            mc.options.keyJump.setDown(true);
            pressedJump = true;
        }
    }

    private static void drawRings(Minecraft mc, LocalPlayer p) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;

        for (JumpRings.Ring r : c.rings) {
            if ((r.isBonzo() ? c.bonzoRings : c.jumpRings) && !(p.distanceToSqr(r.x, r.y, r.z) > 1024.0)) {
                ParticleOptions particle = r.isBonzo() ? ParticleTypes.FLAME : ParticleTypes.ELECTRIC_SPARK;
                int points = Math.max(12, (int)(r.radius * 8.0));

                for (int i = 0; i < points; i++) {
                    double a = (Math.PI * 2) * i / points;
                    mc.level.addParticle(particle, r.x + Math.cos(a) * r.radius, r.y + 0.1, r.z + Math.sin(a) * r.radius, 0.0, 0.0, 0.0);
                }

                if (r.isBonzo()) {
                    drawArrow(mc, r);
                }
            }
        }
    }

    private static void drawArrow(Minecraft mc, JumpRings.Ring r) {
        double rad = Math.toRadians(r.yaw);
        double dx = -Math.sin(rad);
        double dz = Math.cos(rad);

        for (double d = 0.0; d <= r.radius; d += 0.25) {
            mc.level.addParticle(ParticleTypes.FLAME, r.x + dx * d, r.y + 0.1, r.z + dz * d, 0.0, 0.0, 0.0);
        }
    }

    public static int nearest(LocalPlayer p) {
        int best = -1;
        double bestDist = Double.MAX_VALUE;
        List<JumpRings.Ring> rings = FlawzerConfig.INSTANCE.rings;

        for (int i = 0; i < rings.size(); i++) {
            JumpRings.Ring r = rings.get(i);
            double d = p.distanceToSqr(r.x, r.y, r.z);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }

        return best;
    }

    public static class Ring {
        public double x;
        public double y;
        public double z;
        public double radius;
        public String type = "jump";
        public float yaw;
        public float pitch;
        transient boolean inside;

        public Ring() {
        }

        public Ring(double x, double y, double z, double radius) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
        }

        public static JumpRings.Ring bonzo(double x, double y, double z, double radius, float yaw, float pitch) {
            JumpRings.Ring r = new JumpRings.Ring(x, y, z, radius);
            r.type = "bonzo";
            r.yaw = yaw;
            r.pitch = pitch;
            return r;
        }

        public boolean isBonzo() {
            return "bonzo".equals(this.type);
        }

        double horizontalDistance(double px, double pz) {
            double dx = px - this.x;
            double dz = pz - this.z;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }
}
