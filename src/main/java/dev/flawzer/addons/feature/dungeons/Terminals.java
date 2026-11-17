package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Terminals, kittycat 1.0.0 for 26.1.2 (CC0).
 *
 * <p>Triggerbot, line for line kittycat's: on START_CLIENT_TICK, if vanilla's crosshair is on a terminal armor stand and
 * no screen is open (any screen: the terminal itself, a leap menu, chat, the inventory), right-click it once; not again
 * until the crosshair is on a terminal at another block x/z.
 *
 * <p>Show Hitbox (changed from kittycat on request): the "Inactive Terminal" and "CLICK HERE" stands of one terminal get
 * one box around both, green when the 3-block crosshair ray reaches it, red when it does not.
 */
public final class Terminals {
    private static final Pattern TERMINAL_REGEX = Pattern.compile("Inactive Terminal|CLICK HERE");

    private record BlockXZ(int x, int z) {
    }

    private static BlockXZ previousXZ;

    /** Where a terminal is: its block x and z, and the block its box starts in. */
    public record Key(int x, int y, int z) {
    }

    /** One terminal: its stands and the box around them. */
    public record Terminal(Key key, AABB box, List<ArmorStand> stands) {
    }

    private Terminals() {
    }

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        if (!(mc.hitResult instanceof EntityHitResult hr)) {
            return;
        }
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.terminals || !c.terminalTriggerbot || Compat.screen(mc) != null || !(hr.getEntity() instanceof ArmorStand)
            || !TERMINAL_REGEX.matcher(hr.getEntity().getName().getString()).matches()) {
            return;
        }
        BlockXZ xz = new BlockXZ((int) hr.getEntity().getX(), (int) hr.getEntity().getZ());
        if (xz.equals(previousXZ)) {
            return;
        }
        previousXZ = xz;
        ClickUtils.clickUse(mc);
    }

    /** END_CLIENT_TICK: emits this tick's boxes, one per terminal. */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.terminals || !c.terminalShowHitbox || mc.level == null) {
            return;
        }
        for (Terminal t : terminals(mc.level)) {
            WorldBoxes.draw(t.box(), ClickUtils.canInteract(t.box(), 3.0) ? WorldBoxes.GREEN : WorldBoxes.RED);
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
}
