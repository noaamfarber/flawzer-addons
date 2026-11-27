package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.dungeons.Superboom;
import dev.flawzer.addons.util.Ticks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Auto Bonzo: swap to Bonzo's Staff, turn to the aim, use it, then turn back to where you were looking.
 *
 * <p>No 0-tick swaps: the swap to the staff, the use and the swap back are each in a different tick. The staff is
 * used at the earliest the tick after the swap went out, and the old slot comes back at the earliest the tick after
 * the use (Swap back delay ticks after it), whatever the turn time. ({@link Ticks} counts the ticks; a tick's held-slot packet goes out in that same
 * tick, before its movement.) It does not start while Superboom is swapping, and Superboom waits for it.
 *
 * <p>The turn is spread over {@link FlawzerConfig#bonzoTurnTicks} ticks each way, eased in and out, instead of a
 * one-tick snap: a smooth turn is what a player's mouse does, and a 90-degree jump in a single tick is not.
 * Everything runs at the start of the client tick (see FlawzerAddons), so each step goes out in that tick's
 * movement packet and the staff is used with the aim the server has already seen.
 */
public final class AutoBonzo {
    /** The mod's Controls category, shared with the menu key. */
    public static final Category CATEGORY = Category.register(Identifier.fromNamespaceAndPath("flawzer", "main"));
    private static KeyMapping key;

    private enum Stage { IDLE, AIM, RETURN }

    private static Stage stage = Stage.IDLE;
    /** Ticks done in the current turn. */
    private static int step;
    private static int savedSlot;
    /** Where the player was looking before the shot; turned back to after it. */
    private static float savedYaw;
    private static float savedPitch;
    /** The current turn: from (fromYaw, fromPitch) to (toYaw, toPitch). */
    private static float fromYaw, fromPitch, toYaw, toPitch;
    /** Jump this many ticks before the shot, so it fires on the way up whatever the turn time. */
    private static final int JUMP_LEAD = 3;
    /** Whether this shot still has its jump to do. */
    private static boolean jumpPending;
    /** The tick ({@link Ticks}) the staff was swapped to, and the tick it was used. */
    private static long swapTick;
    private static long useTick;
    /** Whether the old slot is back after this shot. */
    private static boolean restored = true;
    /** The hotbar slot the staff was swapped to. */
    private static int staffSlot = -1;

    private AutoBonzo() {
    }

    public static void register() {
        key = Compat.registerKey(new KeyMapping("key.flawzer.auto_bonzo", 5, CATEGORY));
    }

    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) {
            stage = Stage.IDLE;
            return;
        }
        switch (stage) {
            case IDLE -> {
                while (key.consumeClick()) {
                    if (FlawzerConfig.INSTANCE.autoBonzo && Compat.screen(mc) == null) {
                        begin(p, p.getYRot(), FlawzerConfig.INSTANCE.bonzoPitch);
                    }
                }
            }
            case AIM -> {
                int ticks = Math.max(1, FlawzerConfig.INSTANCE.bonzoTurnTicks);
                // Time the jump to the flick: take off JUMP_LEAD ticks before the staff fires.
                // step is the turn ticks already done, so this tick is step + 1 and the shot is on tick `ticks`.
                if (jumpPending && ticks - step <= JUMP_LEAD + 1) {
                    jumpIfGrounded(mc, p);
                }
                // Aimed, and not the tick the staff was swapped to: fire with the aim this tick's packet carries,
                // then turn home. The slot goes back next tick (RETURN), not in this one.
                if (turn(p) && Ticks.now() > swapTick) {
                    dev.flawzer.addons.util.FsmActions.mark();
                    mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
                    useTick = Ticks.now();
                    startTurn(p, savedYaw, savedPitch);
                    stage = Stage.RETURN;
                }
            }
            case RETURN -> {
                if (!restored && p.getInventory().getSelectedSlot() != staffSlot) {
                    // You changed slot yourself while it waited: yours now, nothing to swap back.
                    restored = true;
                }
                // Swap back delay ticks after the use, and never in the use's own tick.
                if (!restored && Ticks.now() >= useTick + Math.max(1, FlawzerConfig.INSTANCE.bonzoSwapBackDelay)) {
                    dev.flawzer.addons.util.FsmActions.mark();
                    p.getInventory().setSelectedSlot(savedSlot);
                    restored = true;
                }
                if (turn(p) && restored) {
                    stage = Stage.IDLE;
                }
            }
        }
    }

    /** Bonzo ring: aim at the ring's stored yaw and pitch. */
    public static void trigger(LocalPlayer p, float yaw, float pitch) {
        if (stage == Stage.IDLE) {
            begin(p, yaw, pitch);
        }
    }

    /** True while a shot is being aimed, fired or turned back from. */
    public static boolean busy() {
        return stage != Stage.IDLE;
    }

    private static void begin(LocalPlayer p, float yaw, float pitch) {
        if (Superboom.busy() || !switchToStaff(p)) {
            return;
        }
        startTurn(p, yaw, pitch);
        stage = Stage.AIM;
        // Jump before the shot so it goes off in the air, on the way up. A short flick jumps straight away;
        // a longer one waits so the jump is still rising when the staff fires (see AIM).
        jumpPending = FlawzerConfig.INSTANCE.bonzoJump;
        if (jumpPending && Math.max(1, FlawzerConfig.INSTANCE.bonzoTurnTicks) <= JUMP_LEAD) {
            jumpIfGrounded(Minecraft.getInstance(), p);
        }
    }

    private static void jumpIfGrounded(Minecraft mc, LocalPlayer p) {
        jumpPending = false;
        if (p.onGround()) {
            JumpRings.jump(mc);
        }
    }

    private static void startTurn(LocalPlayer p, float yaw, float pitch) {
        fromYaw = p.getYRot();
        fromPitch = p.getXRot();
        // Shortest way round, so turning from 170 to -170 goes 20 degrees, not 340.
        toYaw = fromYaw + Mth.wrapDegrees(yaw - fromYaw);
        toPitch = Mth.clamp(pitch, -90f, 90f);
        step = 0;
    }

    /**
     * Move one tick along the current turn. Returns true once the aim has arrived. With bonzoTurnTicks 0 the whole
     * turn is a single step: the old instant snap.
     */
    private static boolean turn(LocalPlayer p) {
        int ticks = Math.max(1, FlawzerConfig.INSTANCE.bonzoTurnTicks);
        step = Math.min(step + 1, ticks);
        float t = (float) step / ticks;
        float eased = t * t * (3f - 2f * t);   // smoothstep: slow start, fast middle, slow finish
        float yaw = Mth.lerp(eased, fromYaw, toYaw);
        p.setYRot(yaw);
        p.setYHeadRot(yaw);
        p.setXRot(Mth.lerp(eased, fromPitch, toPitch));
        return step >= ticks;
    }

    /**
     * Get the staff into the hand. Already held: nothing to swap, and nothing to swap back. Otherwise, with Auto swap on,
     * swap to it from the hotbar, and back after the shot if Swap back is on (off: the hand stays on the staff); with
     * Auto swap off, no shot.
     */
    private static boolean switchToStaff(LocalPlayer p) {
        savedSlot = p.getInventory().getSelectedSlot();
        savedYaw = p.getYRot();
        savedPitch = p.getXRot();
        if (isStaff(p.getInventory().getItem(savedSlot))) {
            // No swap went out, so no tick to wait for before the use.
            swapTick = Ticks.now() - 1;
            restored = true;
            return true;
        }
        if (!FlawzerConfig.INSTANCE.bonzoAutoSwap) {
            Compat.actionBar(p, Component.literal("§c[FS] Hold Bonzo's Staff (Auto swap is off)"));
            return false;
        }
        int slot = findStaff(p);
        if (slot < 0) {
            Compat.actionBar(p, Component.literal("§c[FS] No Bonzo's Staff in your hotbar"));
            return false;
        }
        dev.flawzer.addons.util.FsmActions.mark();
        p.getInventory().setSelectedSlot(slot);
        staffSlot = slot;
        swapTick = Ticks.now();
        // Swap back off: there is nothing to restore, the hand stays on the staff.
        restored = !FlawzerConfig.INSTANCE.bonzoSwapBack;
        return true;
    }

    private static boolean isStaff(ItemStack stack) {
        return !stack.isEmpty() && stack.getHoverName().getString().contains("Bonzo's Staff");
    }

    private static int findStaff(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            if (isStaff(p.getInventory().getItem(i))) {
                return i;
            }
        }
        return -1;
    }
}
