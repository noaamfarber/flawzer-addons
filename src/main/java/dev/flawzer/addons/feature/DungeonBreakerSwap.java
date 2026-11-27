package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.dungeons.DungeonBreaker;
import dev.flawzer.addons.feature.dungeons.Superboom;
import dev.flawzer.addons.util.Ticks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Dungeon Breaker auto swap: when you look at a block added with {@code /fs blocks add [color] on}, from up to Swap range
 * blocks away, swap the hotbar to the Dungeonbreaker; with Swap back on, once every highlighted block within 3 blocks
 * of you is mined and no swap block is in sight, for Swap back delay ticks, swap back to the slot you came from.
 *
 * <p>No 0-tick swaps. A swap is the only thing its tick does with the hand: it waits while the player is clicking,
 * mining or using an item, while Auto Bonzo or Superboom are mid-swap, and whenever the held slot has already changed
 * this tick (a scroll, a number key, another feature's swap). It runs last in START_CLIENT_TICK, after the Dungeon
 * Breaker triggerbot, and the triggerbot waits Swap delay ticks after a swap of ours before it mines ({@link #mayMine}).
 * The swap back waits until mining has stopped, so it never shares a tick with a left click either.
 *
 * <p>It swaps once per look: if you swap away yourself while still looking at the block, it leaves you alone until you
 * look away (or at another swap block); and if you change slot yourself after its swap, it does not swap back.
 */
public final class DungeonBreakerSwap {
    /** Hypixel's SkyBlock item ID for the Dungeonbreaker (its custom_data "id"), as in {@link DungeonBreaker}. */
    private static final String ITEM_ID = "DUNGEONBREAKER";
    /** The held slot at the end of last tick; a different slot now means a swap already happened this tick. */
    private static int lastSlot = -1;
    /** The swap block being looked at, and whether this look has swapped already. */
    private static BlockPos lookingAt;
    private static boolean swappedThisLook;
    /** So "no Dungeonbreaker in your hotbar" is said once per look, not every tick. */
    private static boolean warned;
    /** Our last swap: when, from which slot, to which slot, whether it is still ours to undo, and the last tick a swap block was in sight. */
    private static long swapTick = Long.MIN_VALUE / 2;
    private static int savedSlot = -1;
    private static int breakerSlot = -1;
    private static boolean ours;
    private static long lastSeen;

    private DungeonBreakerSwap() {
    }

    /** False for Swap delay ticks after a swap of ours: the triggerbot does not mine before. */
    public static boolean mayMine() {
        return !ours || Ticks.now() >= swapTick + Math.max(1, FlawzerConfig.INSTANCE.dungeonBreakerSwapDelay);
    }

    /** START_CLIENT_TICK, after DungeonBreaker.tick and Superboom.tick. */
    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) {
            lastSlot = -1;
            lookingAt = null;
            ours = false;
            return;
        }
        long now = Ticks.now();
        int slot = p.getInventory().getSelectedSlot();
        boolean slotSteady = slot == lastSlot;
        lastSlot = slot;
        if (ours && slot != breakerSlot) {
            // You changed slot yourself: yours now, nothing to swap back.
            ours = false;
        }

        FlawzerConfig c = FlawzerConfig.INSTANCE;
        boolean on = c.dungeonBreaker && c.dungeonBreakerAutoSwap;
        BlockPos target = on ? swapTarget(mc, p) : null;
        if (target != null) {
            lastSeen = now;
        }
        if (target == null || !target.equals(lookingAt)) {
            lookingAt = target;
            swappedThisLook = false;
            warned = false;
        }

        boolean handFree = slotSteady && !AutoBonzo.busy() && !Superboom.busy() && !busyHand(mc, p)
            && Compat.screen(mc) == null;
        // Still blocks to mine near you: no swap back yet.
        if (ours && unminedNear(mc, p)) {
            lastSeen = now;
        }
        // Swap back: every highlighted block within 3 blocks of you mined, no swap block in sight, both for Swap back
        // delay ticks, and not in the tick of the swap.
        if (ours && c.dungeonBreakerSwapBack && target == null && handFree && now > swapTick
            && now - lastSeen >= Math.max(1, c.dungeonBreakerSwapBackDelay) && savedSlot >= 0) {
            dev.flawzer.addons.util.FsmActions.mark();
            p.getInventory().setSelectedSlot(savedSlot);
            lastSlot = savedSlot;
            ours = false;
            return;
        }

        if (!on || target == null || swappedThisLook || Compat.screen(mc) != null) {
            return;
        }
        if (isBreaker(p.getMainHandItem())) {
            // Already in hand (yours or ours): nothing to do for this look.
            swappedThisLook = true;
            return;
        }
        // Never in the same tick as anything else done with the hand.
        if (!handFree) {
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
        savedSlot = slot;
        breakerSlot = breaker;
        swapTick = now;
        ours = true;
        dev.flawzer.addons.util.FsmActions.mark();
        p.getInventory().setSelectedSlot(breaker);
        lastSlot = breaker;
        swappedThisLook = true;
    }

    /** How close (blocks, from the middle of your body to a block's centre) a highlighted block keeps the swap. */
    static final double NEAR = 3.0;

    /** Whether a switched-on highlighted block within {@link #NEAR} blocks of you is still there (not mined). */
    static boolean unminedNear(Minecraft mc, LocalPlayer p) {
        net.minecraft.world.phys.Vec3 body = p.position().add(0, p.getBbHeight() / 2, 0);
        for (DungeonBreaker.Block b : FlawzerConfig.INSTANCE.dungeonBreakerBlocks) {
            if (b.enabled && body.distanceToSqr(b.x + 0.5, b.y + 0.5, b.z + 0.5) <= NEAR * NEAR
                && !mc.level.getBlockState(new BlockPos(b.x, b.y, b.z)).isAir()) {
                return true;
            }
        }
        return false;
    }

    /** True when this tick already has a click, a held mouse button, mining or item use. */
    private static boolean busyHand(Minecraft mc, LocalPlayer p) {
        return mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()
            || mc.options.keyAttack.clickCount > 0 || mc.options.keyUse.clickCount > 0
            || mc.gameMode.isDestroying() || p.isUsingItem();
    }

    /**
     * The swap block your look ray hits within Swap range, or null. The ray is Minecraft's own (Entity.pick, blocks
     * only): it reads the world and sends nothing.
     */
    private static BlockPos swapTarget(Minecraft mc, LocalPlayer p) {
        double range = Math.max(1.0, Math.min(30.0, FlawzerConfig.INSTANCE.dungeonBreakerSwapRange));
        HitResult hit = p.pick(range, 1.0f, false);
        if (!(hit instanceof BlockHitResult hr) || hr.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hr.getBlockPos();
        for (DungeonBreaker.Block b : FlawzerConfig.INSTANCE.dungeonBreakerBlocks) {
            if (b.swap && b.enabled && b.x == pos.getX() && b.y == pos.getY() && b.z == pos.getZ()) {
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
