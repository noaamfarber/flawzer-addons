package dev.flawzer.addons.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Clicks for the dungeon features, ported from kittycat's ClickUtils / Utils (CC0). */
public final class ClickUtils {
    private ClickUtils() {
    }

    /**
     * Right-click exactly as the player does: Minecraft consumes the click later in this same tick and uses whatever
     * the crosshair is on. Call it from START_CLIENT_TICK.
     */
    public static void clickUse(Minecraft mc) {
        FsmActions.mark();
        mc.options.keyUse.clickCount++;
    }

    /**
     * Left-click exactly as the player does: Minecraft consumes the click later in this same tick and hits whatever the
     * crosshair is on. Call it from START_CLIENT_TICK.
     */
    public static void clickAttack(Minecraft mc) {
        FsmActions.mark();
        mc.options.keyAttack.clickCount++;
    }

    /** True when the player's look ray, {@code range} blocks long, passes through {@code box}. */
    public static boolean canInteract(AABB box, double range) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        Vec3 start = player.getEyePosition();
        Vec3 end = start.add(player.getLookAngle().scale(range));
        return box.clip(start, end).isPresent();
    }
}
