package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Terminals, ported from kittycat 1.0.0 for 26.1.2 (CC0). Triggerbot: right-clicks a terminal's armor stand once when
 * the crosshair lands on it (not again until you look at a terminal at another x/z). Show Hitbox: each terminal's box,
 * green when the 3-block crosshair ray reaches it, red when it does not.
 */
public final class Terminals {
    private static final Pattern TERMINAL_REGEX = Pattern.compile("Inactive Terminal|CLICK HERE");

    private record BlockXZ(int x, int z) {
    }

    private static BlockXZ previousXZ;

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

    /** END_CLIENT_TICK: emits this tick's boxes. */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.terminals || !c.terminalShowHitbox || mc.level == null) {
            return;
        }
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof ArmorStand stand && TERMINAL_REGEX.matcher(stand.getName().getString()).matches()) {
                AABB box = stand.getBoundingBox();
                WorldBoxes.draw(box, ClickUtils.canInteract(box, 3.0) ? WorldBoxes.GREEN : WorldBoxes.RED);
            }
        }
    }
}
