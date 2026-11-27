package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.Ticks;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * Route recorder: run P3 once and your jumps, edge jumps and bonzo shots become rings in a ring set.
 *
 * <ul>
 * <li>A jump from the ground while moving is a jump ring, or an edge ring if the block ran out right in front of you.
 * A jump ring jumps as you step in, so it is placed just ahead of where you took off: its near side is your takeoff
 * spot. An edge ring is placed around the last stretch before the edge, so you are in it when you reach the edge.</li>
 * <li>A Bonzo's Staff shot (yours or Auto Bonzo's) is a bonzo ring where it fired, aimed the way it fired.</li>
 * <li>Not recorded: standing jumps, a jump Auto Bonzo makes before its shot, the bounce a shot gives you, and a second
 * ring of the same kind within a block of one just recorded.</li>
 * </ul>
 *
 * While recording, the set being recorded is drawn but does not fire, so the new rings never jump you mid-run. It only
 * reads what you do: it sends nothing. One /fs ring undo takes back the whole recording.
 */
public final class RouteRecorder {
    /** A bounce from the staff within this many ticks of a shot is not your jump. */
    private static final int BOUNCE_TICKS = 25;
    /** Faster than this upwards after leaving the ground: a jump (one tick after a vanilla jump it is about 0.33). */
    private static final double JUMP_VY = 0.2;
    /** Slower than this along the ground: a standing jump. */
    private static final double MIN_STEP = 0.05;
    /** Two rings of a kind closer than this: the second is the same spot. */
    private static final double SAME_SPOT = 1.0;

    private static String set;
    private static int jump;
    private static int edge;
    private static int bonzo;
    private static boolean wasOnGround = true;
    private static double groundX;
    private static double groundY;
    private static double groundZ;
    private static double stepX;
    private static double stepZ;
    private static long lastShotTick = Long.MIN_VALUE / 2;

    private RouteRecorder() {
    }

    public static void register() {
        // Only looks at the use and lets it go on as it would anyway (PASS).
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() && set != null && player instanceof LocalPlayer p && isStaff(p.getItemInHand(hand))) {
                lastShotTick = Ticks.now();
                JumpRings.Ring r = JumpRings.Ring.bonzo(p.getX(), p.getY(), p.getZ(), size(), p.getYRot(), p.getXRot());
                add(p, r, "bonzo");
            }
            return InteractionResult.PASS;
        });
    }

    public static boolean recording() {
        return set != null;
    }

    /** The set being recorded, or null. */
    public static String set() {
        return set;
    }

    /** {jump, edge, bonzo} recorded so far. */
    public static int[] counts() {
        return new int[]{jump, edge, bonzo};
    }

    /** Start recording into {@code name}: made if new, switched on, and where new rings go. */
    public static void start(String name, LocalPlayer p) {
        RingHistory.save("the recorded route in " + name);
        RingSets.select(name);
        set = name;
        jump = edge = bonzo = 0;
        wasOnGround = p == null || p.onGround();
        if (p != null) {
            groundX = p.getX();
            groundY = p.getY();
            groundZ = p.getZ();
        }
        stepX = stepZ = 0;
    }

    /** Stop; returns what was recorded, {jump, edge, bonzo}, or null if it was not recording. */
    public static int[] stop() {
        if (set == null) {
            return null;
        }
        set = null;
        FlawzerConfig.save();
        return counts();
    }

    /** END_CLIENT_TICK, after you moved this tick. */
    public static void tick(Minecraft mc) {
        if (set == null) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            // Left the world: the recording ends here, with what it has.
            stop();
            return;
        }
        boolean onGround = p.onGround();
        if (onGround) {
            stepX = p.getX() - groundX;
            stepZ = p.getZ() - groundZ;
            groundX = p.getX();
            groundY = p.getY();
            groundZ = p.getZ();
        } else if (wasOnGround) {
            leftGround(mc, p);
        }
        wasOnGround = onGround;
    }

    private static void leftGround(Minecraft mc, LocalPlayer p) {
        double vy = p.getDeltaMovement().y;
        // Walked off an edge (falling), or swimming, flying or riding: not a jump.
        if (vy <= JUMP_VY || p.isInWater() || p.getAbilities().flying || p.isPassenger()) {
            return;
        }
        // Auto Bonzo jumps before its shot, and the shot bounces you: both are the bonzo ring's, not jumps of yours.
        if (AutoBonzo.busy() || Ticks.now() - lastShotTick <= BOUNCE_TICKS) {
            return;
        }
        // Where you took off and which way you were going: the last tick on the ground and the step that took you
        // there, or this tick's step if that one was too short.
        double dx = p.getX() - groundX;
        double dz = p.getZ() - groundZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < MIN_STEP) {
            dx = stepX;
            dz = stepZ;
            len = Math.sqrt(dx * dx + dz * dz);
        }
        if (len < MIN_STEP) {
            Compat.actionBar(p, Component.literal("§7[FS] Standing jump: not recorded"));
            return;
        }
        double ux = dx / len;
        double uz = dz / len;
        double r = size();
        // The edge test uses your step on the ground (the jump's own step is longer: sprint-jumping adds a boost).
        double groundStep = Math.hypot(stepX, stepZ);
        if (edgeAhead(mc, p, ux, uz, groundStep >= MIN_STEP ? groundStep : len)) {
            add(p, JumpRings.Ring.edge(groundX - ux * r * 0.5, groundY, groundZ - uz * r * 0.5, r), "edge");
        } else {
            add(p, new JumpRings.Ring(groundX + ux * r, groundY, groundZ + uz * r, r), "jump");
        }
    }

    /**
     * Whether the block ended right in front of you when you jumped: one more step would have put the front of your
     * hitbox past the edge, with no ground under it. That is where an edge ring jumps (at the last tick with ground, or
     * a little before it with Edge distance); a jump further back from the edge is a jump ring.
     */
    private static boolean edgeAhead(Minecraft mc, LocalPlayer p, double ux, double uz, double step) {
        double reach = p.getBbWidth() / 2 + step + 0.05;
        double x = groundX + ux * reach;
        double z = groundZ + uz * reach;
        AABB under = new AABB(x - 0.05, groundY - 0.2, z - 0.05, x + 0.05, groundY - 0.01, z + 0.05);
        return mc.level.noCollision(p, under);
    }

    private static void add(LocalPlayer p, JumpRings.Ring r, String kind) {
        for (JumpRings.Ring other : FlawzerConfig.INSTANCE.rings) {
            if (other.set.equals(set) && other.type.equals(r.type) && Math.abs(other.y - r.y) < 1.5
                && Math.hypot(other.x - r.x, other.z - r.z) < SAME_SPOT) {
                return;
            }
        }
        r.set = set;
        FlawzerConfig.INSTANCE.rings.add(r.placedHere());
        switch (kind) {
            case "jump" -> jump++;
            case "edge" -> edge++;
            default -> bonzo++;
        }
        FlawzerConfig.save();
        Compat.actionBar(p, Component.literal("§b[FS] §fRecorded " + kind + " ring §7(" + jump + " jump, " + edge
            + " edge, " + bonzo + " bonzo in " + set + ")"));
    }

    private static double size() {
        return Math.max(0.5, Math.min(3.0, FlawzerConfig.INSTANCE.recordRingSize));
    }

    private static boolean isStaff(ItemStack stack) {
        return !stack.isEmpty() && stack.getHoverName().getString().contains("Bonzo's Staff");
    }
}
