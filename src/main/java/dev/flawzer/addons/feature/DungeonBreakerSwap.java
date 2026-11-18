package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.dungeons.DungeonBreaker;
import dev.flawzer.addons.feature.dungeons.Superboom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Dungeon Breaker auto swap: when the crosshair lands on one of the blocks chosen with {@code /fs blocks add}, swap the
 * hotbar to the Dungeonbreaker. Its own setting (Dungeon Breaker &gt; Auto swap) turns it off.
 *
 * <p>No 0-tick swaps. The swap is the only thing this tick does with the hand: it waits while the player is clicking,
 * mining or using an item, while Auto Bonzo or Superboom are mid-swap, and whenever the held slot has already changed
 * this tick (a scroll, a number key, another feature's swap). It runs last in START_CLIENT_TICK, after the Dungeon
 * Breaker triggerbot, so the triggerbot sees the Dungeonbreaker from the next tick on and the left click never shares
 * the swap's tick.
 *
 * <p>It swaps once per look: if you swap away yourself while still looking at the block, it leaves you alone until you
 * look away (or at another chosen block). It does not swap back.
 */
public final class DungeonBreakerSwap {
    /** Hypixel's SkyBlock item ID for the Dungeonbreaker (its custom_data "id"), as in {@link DungeonBreaker}. */
    private static final String ITEM_ID = "DUNGEONBREAKER";
    /** The held slot at the end of last tick; a different slot now means a swap already happened this tick. */
    private static int lastSlot = -1;
    /** The chosen block being looked at, and whether this look has swapped already. */
    private static BlockPos lookingAt;
    private static boolean swappedThisLook;
    /** So "no Dungeonbreaker in your hotbar" is said once per look, not every tick. */
    private static boolean warned;

    private DungeonBreakerSwap() {
    }

    /** START_CLIENT_TICK, after DungeonBreaker.tick and Superboom.tick. */
    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) {
            lastSlot = -1;
            lookingAt = null;
            return;
        }
        int slot = p.getInventory().getSelectedSlot();
        boolean slotSteady = slot == lastSlot;
        lastSlot = slot;

        BlockPos target = chosenTarget(mc);
        if (target == null || !target.equals(lookingAt)) {
            lookingAt = target;
            swappedThisLook = false;
            warned = false;
        }

        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (target == null || swappedThisLook || !c.dungeonBreaker || !c.dungeonBreakerAutoSwap
            || Compat.screen(mc) != null) {
            return;
        }
        if (isBreaker(p.getMainHandItem())) {
            // Already in hand (yours or ours): nothing to do for this look.
            swappedThisLook = true;
            return;
        }
        // Never in the same tick as anything else done with the hand.
        if (!slotSteady || AutoBonzo.busy() || Superboom.busy() || busyHand(mc, p)) {
            return;
        }
        int breaker = findBreaker(p);
        if (breaker < 0) {
            if (!warned) {
                Compat.actionBar(p, net.minecraft.network.chat.Component.literal("§c[FS] No Dungeonbreaker in your hotbar"));
                warned = true;
            }
            return;
        }
        p.getInventory().setSelectedSlot(breaker);
        lastSlot = breaker;
        swappedThisLook = true;
    }

    /** True when this tick already has a click, a held mouse button, mining or item use. */
    private static boolean busyHand(Minecraft mc, LocalPlayer p) {
        return mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()
            || mc.options.keyAttack.clickCount > 0 || mc.options.keyUse.clickCount > 0
            || mc.gameMode.isDestroying() || p.isUsingItem();
    }

    /** The chosen (highlighted) block under the crosshair, or null. */
    private static BlockPos chosenTarget(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hr) || hr.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hr.getBlockPos();
        for (DungeonBreaker.Block b : FlawzerConfig.INSTANCE.dungeonBreakerBlocks) {
            if (b.x == pos.getX() && b.y == pos.getY() && b.z == pos.getZ()) {
                return pos.immutable();
            }
        }
        return null;
    }

    private static boolean isBreaker(ItemStack stack) {
        return !stack.isEmpty()
            && ITEM_ID.equals(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr("id", ""));
    }

    private static int findBreaker(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            if (isBreaker(p.getInventory().getItem(i))) {
                return i;
            }
        }
        return -1;
    }
}
