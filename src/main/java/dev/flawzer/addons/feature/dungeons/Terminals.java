package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Terminals, ported from kittycat (CC0). Triggerbot: right-clicks a terminal's armor stand once when the crosshair
 * lands on it (not again until you look at a different terminal). Show Hitbox: draws each terminal's box through
 * walls, green when your crosshair ray (3 blocks) reaches it, red when it does not.
 */
public final class Terminals {
    private static final Set<String> TERMINAL_NAMES = Set.of("Inactive Terminal", "CLICK HERE");

    private record BlockXZ(int x, int z) {
    }

    private static BlockXZ previousXZ;

    private Terminals() {
    }

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!(mc.hitResult instanceof EntityHitResult hr)) {
            return;
        }
        Entity entity = hr.getEntity();
        if (!c.terminals || !c.terminalTriggerbot || Compat.screen(mc) != null || !isTerminal(entity)) {
            return;
        }
        BlockXZ xz = new BlockXZ((int) entity.getX(), (int) entity.getZ());
        if (xz.equals(previousXZ)) {
            return;
        }
        previousXZ = xz;
        ClickUtils.clickUse(mc);
    }

    /** END_CLIENT_TICK: emits this tick's boxes. */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.terminals || !c.terminalShowHitbox || mc.level == null) {
            return;
        }
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (isTerminal(entity) && entity.isAlive()) {
                AABB box = entity.getBoundingBox();
                WorldBoxes.draw(box, ClickUtils.canInteract(box, 3.0) ? WorldBoxes.GREEN : WorldBoxes.RED);
            }
        }
    }

    private static boolean isTerminal(Entity entity) {
        return entity instanceof ArmorStand && TERMINAL_NAMES.contains(entity.getName().getString());
    }
}
