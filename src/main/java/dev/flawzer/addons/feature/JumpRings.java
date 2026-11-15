package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public final class JumpRings {
    public static final String JUMP = "jump";
    public static final String BONZO = "bonzo";
    /** Rings are drawn this far above where they were placed, so they sit on the ground rather than in it. */
    private static final double RING_LIFT = 0.05;
    private static final float LINE_WIDTH = 2.5f;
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
                    if (in && !r.inside && c.autoBonzo && c.bonzoRings && !screenOpen) {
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

    /**
     * END_CLIENT_TICK: every ring as a line on the ground, jump rings and bonzo rings in their colours, at any distance
     * and through blocks. Lines rather than particles, so they show with particles turned off. A bonzo ring also gets an
     * arrow from its centre in the direction it shoots.
     */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.showRings || mc.level == null || mc.player == null) {
            return;
        }
        for (JumpRings.Ring r : c.rings) {
            int argb = 0xFF000000 | (r.isBonzo() ? c.bonzoRingColor : c.jumpRingColor);
            double y = r.y + RING_LIFT;
            int points = Mth.clamp((int) (r.radius * 12.0), 24, 96);
            Vec3 previous = null;
            for (int i = 0; i <= points; i++) {
                double a = (Math.PI * 2) * i / points;
                Vec3 point = new Vec3(r.x + Math.cos(a) * r.radius, y, r.z + Math.sin(a) * r.radius);
                if (previous != null) {
                    line(previous, point, argb);
                }
                previous = point;
            }
            if (r.isBonzo()) {
                drawArrow(r, y, argb);
            }
        }
    }

    private static void drawArrow(JumpRings.Ring r, double y, int argb) {
        double rad = Math.toRadians(r.yaw);
        double dx = -Math.sin(rad);
        double dz = Math.cos(rad);
        Vec3 centre = new Vec3(r.x, y, r.z);
        Vec3 tip = centre.add(dx * r.radius, 0.0, dz * r.radius);
        line(centre, tip, argb);
        double head = Math.min(0.6, r.radius * 0.4);
        for (int side = -1; side <= 1; side += 2) {
            double a = rad + side * Math.toRadians(150.0);
            line(tip, tip.add(-Math.sin(a) * head, 0.0, Math.cos(a) * head), argb);
        }
    }

    private static void line(Vec3 from, Vec3 to, int argb) {
        Gizmos.line(from, to, argb, LINE_WIDTH).setAlwaysOnTop();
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
