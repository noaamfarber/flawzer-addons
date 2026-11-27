package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.Ticks;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * P3 rings. A jump ring jumps as you step into it, and again each time you land back in it (Re-jump delay apart); a bonzo ring fires Auto Bonzo as you reach it. An edge ring
 * is armed when you walk into it and then jumps at the edge of the block you are running on: as soon as the edge is
 * under the front of you (as far over it as Edge distance says), and in any case on the last tick you still have ground
 * under you, so it does not run off at high speed. After it jumps you, it arms again as soon as you land back inside
 * it, so every edge you reach while in the ring jumps you (no sooner than Re-jump delay ticks after the last jump);
 * walking in again arms it too.
 */
public final class JumpRings {
    public static final String JUMP = "jump";
    public static final String BONZO = "bonzo";
    public static final String EDGE = "edge";
    /** How finely the ground under the player is sampled for the edge, in blocks. */
    private static final double EDGE_STEP = 0.1;
    /** An armed edge ring stays armed this far past its own edge, for an edge a little beyond it. */
    private static final double EDGE_ARM_REACH = 16.0;
    /**
     * Next tick's step is worked out the way Minecraft moves you (see {@link #nextStep}); this little extra, in blocks,
     * covers rounding, so a step that only just keeps you on the block is never trusted.
     */
    private static final double EDGE_MARGIN = 0.005;
    /** Rings are drawn this far above where they were placed, so they sit on the ground rather than in it. */
    private static final double RING_LIFT = 0.05;
    private static final float LINE_WIDTH = 2.5f;
    /** True while the jump key is held down by us (for one tick), not by the player. */
    private static boolean pressedJump;
    /** The jump key's press count when we pressed it: more by the time we let go means you pressed it yourself. */
    private static int pressedJumpClicks;

    private JumpRings() {
    }

    public static void tick(Minecraft mc) {
        // Let go of a jump we pressed last tick (only if we were the ones holding it).
        if (pressedJump) {
            // Pressed space yourself meanwhile: the key is yours (down while you hold it), so leave it as it is.
            if (mc.options.keyJump.clickCount == pressedJumpClicks) {
                mc.options.keyJump.setDown(false);
            }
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
                if (!RingSets.active(r)) {
                    // Its set is off. Treated as just placed, so switching the set on while you stand in it does not
                    // fire it: only stepping in afterwards does.
                    r.placedHere();
                    r.armed = false;
                    r.relanding = false;
                    continue;
                }
                boolean yOk = Math.abs(p.getY() - r.y) <= 1.5;
                double now = r.horizontalDistance(p.getX(), p.getZ());
                if (r.isBonzo()) {
                    // Start the shot early by however far the player will run while AutoBonzo turns to the aim, so
                    // the staff fires where the ring is at any speed: the faster you go, the earlier it starts.
                    // At least 1: the staff is used the tick after the swap at the earliest (no 0-tick swap).
                    int lead = Math.max(1, c.bonzoTurnTicks) + Math.max(0, c.bonzoEarlyTicks);
                    double aheadX = p.getX() + (p.getX() - p.xo) * lead;
                    double aheadZ = p.getZ() + (p.getZ() - p.zo) * lead;
                    double ahead = r.horizontalDistance(aheadX, aheadZ);
                    boolean in = yOk && (now < r.radius || ahead < r.radius);
                    if (in && !r.inside && c.autoBonzo && c.bonzoRings && !screenOpen) {
                        AutoBonzo.trigger(p, r.yaw, r.pitch);
                    }

                    r.inside = in;
                } else if (r.isEdge()) {
                    // Walking in arms it; it stays armed until it has jumped, or you are well away from it.
                    if (c.squareEdgeRings) {
                        now = squareDistance(r, p.getX(), p.getZ());
                    }
                    // Last tick's whole step counts, not only where it ended: at 600 speed a step (about 1.1 blocks)
                    // can carry you right over a small ring between two ticks, and then it would never arm.
                    boolean in = yOk && (now < r.radius || (c.squareEdgeRings
                        ? squareSegmentHits(r, p.xo, p.zo, p.getX(), p.getZ())
                        : segmentDistance(r, p.xo, p.zo, p.getX(), p.getZ()) < r.radius));
                    if (in && !r.inside) {
                        r.armed = true;
                    }
                    r.inside = in;
                    // After it jumped you: in the air, then landing back inside the ring arms it for the next edge.
                    if (r.relanding) {
                        if (!p.onGround()) {
                            r.leftGround = true;
                        } else if (r.leftGround) {
                            r.relanding = false;
                            r.leftGround = false;
                            if (in) {
                                r.armed = true;
                            }
                        }
                    }
                    if (r.armed && (now > r.radius + EDGE_ARM_REACH || Math.abs(p.getY() - r.y) > 3.0)) {
                        r.armed = false;
                    }
                    // Edge rings are their own feature: Jump Rings can be off.
                    // Re-jump delay: after this ring jumped you, it waits that many ticks before it jumps you again.
                    boolean rested = Ticks.now() - r.lastJumpTick >= Math.max(0, c.edgeRejumpDelay);
                    if (r.armed && rested && !jumped && c.edgeRings && !screenOpen
                        && edgeJump(mc.level, p, c.edgeLastTick ? -1 : c.edgeDistance)) {
                        jump(mc);
                        jumped = true;
                        r.armed = false;
                        r.relanding = true;
                        r.leftGround = false;
                        r.lastJumpTick = Ticks.now();
                    }
                } else {
                    // Jump rings jump as you step in. At speed one step can be longer than the ring is wide, so a step
                    // that will pass through the ring before next tick counts as stepping in too.
                    boolean in = yOk && (c.squareJumpRings
                        ? squareDistance(r, p.getX(), p.getZ()) < r.radius
                            || squareSegmentHits(r, p.getX(), p.getZ(), nextX, nextZ)
                        : now < r.radius || segmentDistance(r, p.getX(), p.getZ(), nextX, nextZ) < r.radius);
                    if (in && !r.inside) {
                        r.armed = true;
                    }
                    r.inside = in;
                    if (!in) {
                        // Left without jumping (stepped in mid-air and out again): wait for the next time in.
                        r.armed = false;
                        r.relanding = false;
                    }
                    // After it jumped you: landing back inside the ring arms it again.
                    if (r.relanding) {
                        if (!p.onGround()) {
                            r.leftGround = true;
                        } else if (r.leftGround) {
                            r.relanding = false;
                            r.leftGround = false;
                            r.armed = true;
                        }
                    }
                    // Stepped in mid-air, it jumps as soon as you land while still in it; and again each time you land
                    // in it, no sooner than Re-jump delay ticks after its last jump.
                    boolean rested = Ticks.now() - r.lastJumpTick >= Math.max(0, c.jumpRejumpDelay);
                    if (r.armed && rested && !jumped && c.jumpRings && !screenOpen && p.onGround()) {
                        jump(mc);
                        jumped = true;
                        r.armed = false;
                        r.relanding = true;
                        r.leftGround = false;
                        r.lastJumpTick = Ticks.now();
                    }
                }
            }
        }
    }

    /** The shortest horizontal distance from the ring's centre to the step from (x1, z1) to (x2, z2). */
    /** For square jump rings: the larger of the x and z distance to the centre (inside while under the radius). */
    static double squareDistance(JumpRings.Ring r, double x, double z) {
        return Math.max(Math.abs(x - r.x), Math.abs(z - r.z));
    }

    /** Whether the step from (x1, z1) to (x2, z2) passes through a square ring (checked along it, 16 points). */
    static boolean squareSegmentHits(JumpRings.Ring r, double x1, double z1, double x2, double z2) {
        for (int i = 0; i <= 16; i++) {
            double t = i / 16.0;
            if (squareDistance(r, x1 + (x2 - x1) * t, z1 + (z2 - z1) * t) < r.radius) {
                return true;
            }
        }
        return false;
    }

    static double segmentDistance(JumpRings.Ring r, double x1, double z1, double x2, double z2) {
        double dx = x2 - x1;
        double dz = z2 - z1;
        double len2 = dx * dx + dz * dz;
        double t = len2 < 1.0E-9 ? 0.0 : Mth.clamp(((r.x - x1) * dx + (r.z - z1) * dz) / len2, 0.0, 1.0);
        return r.horizontalDistance(x1 + dx * t, z1 + dz * t);
    }

    /**
     * Whether an armed edge ring jumps this tick: you are on the ground, and this tick's step would leave nothing under
     * your hitbox, so this is the last tick you can still jump from the block: the longest jump there is, at any speed
     * (at 600 speed you cover more than a block a tick, so the edge passes under you between two ticks). With an
     * {@code inset} of 0 or more (Jump at the last tick off), it also jumps as soon as the edge is under the front of
     * you ({@link #edgeAhead}, with Edge distance), which can be a tick or two earlier at low speed. It asks Minecraft's
     * own collision check whether the ground is there.
     */
    static boolean edgeJump(ClientLevel level, LocalPlayer p, double inset) {
        if (!p.onGround()) {
            return false;
        }
        if (inset >= 0 && edgeAhead(level, p, inset)) {
            return true;
        }
        Vec3 step = nextStep(level, p);
        double len = Math.sqrt(step.x * step.x + step.z * step.z);
        if (len < 1.0E-3) {
            return false;
        }
        double dx = step.x * (len + EDGE_MARGIN) / len;
        double dz = step.z * (len + EDGE_MARGIN) / len;
        AABB next = p.getBoundingBox().move(dx, 0.0, dz);
        if (!level.isLoaded(BlockPos.containing(next.getCenter()))) {
            return false;
        }
        // A thin slab just under next tick's feet: if no block reaches into it, there is no ground there.
        AABB under = new AABB(next.minX, next.minY - 0.1, next.minZ, next.maxX, next.minY - 1.0E-4, next.maxZ);
        return level.noBlockCollision(p, under);
    }

    /**
     * This tick's horizontal step on the ground, the way Minecraft works it out (LivingEntity.travel): the velocity left
     * over from last tick, plus your input (last tick's, still held) times your speed, scaled for the block's friction.
     * Read from the player only; nothing is sent.
     */
    static Vec3 nextStep(ClientLevel level, LocalPlayer p) {
        Vec3 v = p.getDeltaMovement();
        float friction = level.getBlockState(p.getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction();
        float speed = p.getSpeed() * (0.21600002f / (friction * friction * friction));
        double ix = p.xxa;
        double iz = p.zza;
        double len2 = ix * ix + iz * iz;
        if (len2 < 1.0E-7) {
            return new Vec3(v.x, 0, v.z);
        }
        if (len2 > 1.0) {
            double len = Math.sqrt(len2);
            ix /= len;
            iz /= len;
        }
        ix *= speed;
        iz *= speed;
        double yaw = Math.toRadians(p.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        return new Vec3(v.x + ix * cos - iz * sin, 0, v.z + iz * cos + ix * sin);
    }

    /**
     * Whether the edge of the block you stand on is under the front of you: on the ground, and somewhere on the line
     * from the middle of your hitbox to its front (the way you face), half a block down, there is air. The hitbox is
     * first shrunk by {@code inset} on every side, so a bigger inset waits until you are further over the edge. Only
     * loaded blocks count: in an unloaded spot nothing is known, so it does not jump.
     */
    static boolean edgeAhead(ClientLevel level, LocalPlayer p, double inset) {
        if (!p.onGround() || !(inset >= 0)) {
            return false;
        }
        AABB box = p.getBoundingBox();
        double halfX = box.getXsize() / 2 - inset;
        double halfZ = box.getZsize() / 2 - inset;
        if (halfX <= 0 || halfZ <= 0) {
            return false;
        }
        double yaw = Math.toRadians(p.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        // How far the shrunk hitbox reaches from its middle in the direction faced.
        double reach = Math.abs(fx) * halfX + Math.abs(fz) * halfZ;
        double cx = (box.minX + box.maxX) / 2;
        double cz = (box.minZ + box.maxZ) / 2;
        double y = box.minY - 0.5;
        int samples = Math.max(1, (int) Math.ceil(reach / EDGE_STEP));
        boolean air = false;
        for (int i = 0; i <= samples; i++) {
            double d = reach * i / samples;
            BlockPos below = BlockPos.containing(cx + fx * d, y, cz + fz * d);
            if (!level.isLoaded(below)) {
                return false;
            }
            air |= level.getBlockState(below).isAir();
        }
        return air;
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
            pressedJumpClicks = mc.options.keyJump.clickCount;
        }
    }

    /**
     * END_CLIENT_TICK: every ring as a line on the ground, jump, edge and bonzo rings in their colours, at any distance
     * and through blocks. Lines rather than particles, so they show with particles turned off. A bonzo ring also gets an
     * arrow from its centre in the direction it shoots.
     */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.showRings || mc.level == null || mc.player == null) {
            return;
        }
        for (JumpRings.Ring r : c.rings) {
            if (!RingSets.visible(r)) {
                continue;
            }
            int argb = 0xFF000000 | (r.isBonzo() ? c.bonzoRingColor : r.isEdge() ? c.edgeRingColor : c.jumpRingColor);
            double y = r.y + RING_LIFT;
            if (r.isEdge() ? c.squareEdgeRings : !r.isBonzo() && c.squareJumpRings) {
                // A square: the radius is half the side.
                Vec3 a = new Vec3(r.x - r.radius, y, r.z - r.radius);
                Vec3 b = new Vec3(r.x + r.radius, y, r.z - r.radius);
                Vec3 d = new Vec3(r.x + r.radius, y, r.z + r.radius);
                Vec3 e = new Vec3(r.x - r.radius, y, r.z + r.radius);
                line(a, b, argb);
                line(b, d, argb);
                line(d, e, argb);
                line(e, a, argb);
                continue;
            }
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
            if (!RingSets.active(r)) {
                continue;
            }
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
        /** The ring set it belongs to (see {@link RingSets}). */
        public String set = RingSets.MAIN;
        public float yaw;
        public float pitch;
        transient boolean inside;
        /** Jump and edge rings: walked into, and not jumped from yet. */
        transient boolean armed;
        /** Jump and edge rings: jumped you, and waiting for you to land (back inside: armed again). */
        transient boolean relanding;
        transient boolean leftGround;
        /** Jump and edge rings: the tick ({@link Ticks}) this ring last jumped you. */
        transient long lastJumpTick = Long.MIN_VALUE / 2;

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

        public static JumpRings.Ring edge(double x, double y, double z, double radius) {
            JumpRings.Ring r = new JumpRings.Ring(x, y, z, radius);
            r.type = EDGE;
            return r;
        }

        /** For a ring placed where you stand: you are already in it, so it waits until you step in next time. */
        public JumpRings.Ring placedHere() {
            this.inside = true;
            return this;
        }

        public boolean isBonzo() {
            return BONZO.equals(this.type);
        }

        public boolean isEdge() {
            return EDGE.equals(this.type);
        }

        double horizontalDistance(double px, double pz) {
            double dx = px - this.x;
            double dz = pz - this.z;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }
}
