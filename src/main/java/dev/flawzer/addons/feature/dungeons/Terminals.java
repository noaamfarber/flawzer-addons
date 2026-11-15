package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Terminals, from kittycat 1.0.0 for 26.1.2 (CC0), with the triggerbot and hitbox reworked.
 *
 * <p>A Hypixel terminal is two armor stands at one spot, "Inactive Terminal" and "CLICK HERE". They are treated as one
 * terminal with one box around both.
 *
 * <p>Triggerbot: the moment your look ray (3 blocks, Hypixel's reach) enters a terminal's box, the terminal's stand is
 * right-clicked in that same tick. It goes by the box, not by what vanilla's crosshair picks, so a teammate, another
 * stand or a block edge in front of it does not hold it up. One click per look: it clicks again only after the ray has
 * left that terminal. Show Hitbox: one box per terminal, green while the ray reaches it, red when it does not.
 */
public final class Terminals {
    private static final Pattern TERMINAL_REGEX = Pattern.compile("Inactive Terminal|CLICK HERE");
    /** Hypixel's survival reach for entities. */
    private static final double REACH = 3.0;

    /** Where a terminal is: its block x and z, and the block its box starts in. */
    public record Key(int x, int y, int z) {
    }

    /** One terminal: its stands and the box around them. */
    public record Terminal(Key key, AABB box, List<ArmorStand> stands) {
    }

    private record Sight(Terminal terminal, ArmorStand stand, Vec3 point, double distanceSqr) {
    }

    /** The terminal clicked last, kept until the look ray leaves it. */
    private static Key clicked;

    private Terminals() {
    }

    /** START_CLIENT_TICK: right-click the terminal in sight, before Minecraft handles this tick's keys and movement. */
    public static void tick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        LocalPlayer player = mc.player;
        if (!c.terminals || !c.terminalTriggerbot || player == null || mc.level == null || mc.gameMode == null) {
            clicked = null;
            return;
        }
        // While a screen is open (the terminal itself, usually) keep the last click, so closing it while still
        // looking at the terminal does not open it again.
        if (Compat.screen(mc) != null) {
            return;
        }
        Sight sight = inSight(mc.level, player);
        if (sight == null) {
            clicked = null;
            return;
        }
        if (sight.terminal().key().equals(clicked)) {
            return;
        }
        // Vanilla ignores right-clicks in these states too.
        if (player.isUsingItem() || player.isHandsBusy() || mc.gameMode.isDestroying()) {
            return;
        }
        if (rightClick(mc, player, sight.stand(), sight.point())) {
            clicked = sight.terminal().key();
        }
    }

    /** END_CLIENT_TICK: emits this tick's boxes. */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.terminals || !c.terminalShowHitbox || mc.level == null) {
            return;
        }
        for (Terminal t : terminals(mc.level)) {
            WorldBoxes.draw(t.box(), ClickUtils.canInteract(t.box(), REACH) ? WorldBoxes.GREEN : WorldBoxes.RED);
        }
    }

    /**
     * The terminals in the level: terminal stands at the same block x/z whose boxes touch or are within a block of
     * each other are one terminal.
     */
    public static List<Terminal> terminals(ClientLevel level) {
        List<Terminal> found = new ArrayList<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand stand) || !TERMINAL_REGEX.matcher(stand.getName().getString()).matches()) {
                continue;
            }
            int x = Mth.floor(stand.getX());
            int z = Mth.floor(stand.getZ());
            AABB box = stand.getBoundingBox();
            int index = -1;
            for (int i = 0; i < found.size(); i++) {
                Terminal t = found.get(i);
                if (t.key().x() == x && t.key().z() == z && t.box().inflate(0.0, 1.0, 0.0).intersects(box)) {
                    index = i;
                    break;
                }
            }
            if (index < 0) {
                List<ArmorStand> stands = new ArrayList<>();
                stands.add(stand);
                found.add(new Terminal(new Key(x, Mth.floor(box.minY), z), box, stands));
            } else {
                Terminal t = found.get(index);
                t.stands().add(stand);
                AABB merged = t.box().minmax(box);
                found.set(index, new Terminal(new Key(x, Mth.floor(merged.minY), z), merged, t.stands()));
            }
        }
        return found;
    }

    /** The nearest terminal box the look ray passes through within reach, and the stand to click on it. */
    private static Sight inSight(ClientLevel level, LocalPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(REACH));
        Sight best = null;
        for (Terminal t : terminals(level)) {
            Vec3 point = t.box().contains(eye) ? eye : t.box().clip(eye, end).orElse(null);
            if (point == null) {
                continue;
            }
            double d = point.distanceToSqr(eye);
            if (best == null || d < best.distanceSqr()) {
                best = new Sight(t, standAt(t, eye, end, point), point, d);
            }
        }
        if (best == null) {
            return null;
        }
        AABB own = best.stand().getBoundingBox();
        Vec3 onStand = new Vec3(Mth.clamp(best.point().x, own.minX, own.maxX), Mth.clamp(best.point().y, own.minY, own.maxY),
            Mth.clamp(best.point().z, own.minZ, own.maxZ));
        return new Sight(best.terminal(), best.stand(), onStand, best.distanceSqr());
    }

    /** The stand the ray hits first; if it only crosses the gap between them, the stand nearest to where it did. */
    private static ArmorStand standAt(Terminal t, Vec3 eye, Vec3 end, Vec3 point) {
        ArmorStand best = null;
        double bestD = Double.MAX_VALUE;
        for (ArmorStand stand : t.stands()) {
            Optional<Vec3> hit = stand.getBoundingBox().clip(eye, end);
            if (hit.isPresent() && hit.get().distanceToSqr(eye) < bestD) {
                bestD = hit.get().distanceToSqr(eye);
                best = stand;
            }
        }
        if (best != null) {
            return best;
        }
        for (ArmorStand stand : t.stands()) {
            double d = stand.getBoundingBox().distanceToSqr(point);
            if (d < bestD) {
                bestD = d;
                best = stand;
            }
        }
        return best;
    }

    /**
     * Right-click {@code stand} the way vanilla's right-click does on an entity under the crosshair: the same reach
     * check and the same interact call, so the same packet. Vanilla swings the arm only when the result's swing comes
     * from the client; a (non-marker) armor stand answers a right-click on the client with SUCCESS_SERVER on 26.1 to
     * 26.3, so vanilla does not swing for a terminal and neither does this.
     */
    private static boolean rightClick(Minecraft mc, LocalPlayer player, ArmorStand stand, Vec3 point) {
        if (!player.isWithinEntityInteractionRange(stand, 0.0)) {
            return false;
        }
        mc.gameMode.interact(player, stand, new EntityHitResult(stand, point), InteractionHand.MAIN_HAND);
        return true;
    }
}
