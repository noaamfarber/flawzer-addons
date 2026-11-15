package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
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
                if (turn(p)) {
                    // Aimed: fire with the aim this tick's packet carries, then put the slot back and turn home.
                    mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
                    p.getInventory().setSelectedSlot(savedSlot);
                    startTurn(p, savedYaw, savedPitch);
                    stage = Stage.RETURN;
                }
            }
            case RETURN -> {
                if (turn(p)) {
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
        if (!switchToStaff(p)) {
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

    private static boolean switchToStaff(LocalPlayer p) {
        int slot = findStaff(p);
        if (slot < 0) {
            Compat.actionBar(p, Component.literal("§c[Flawzer] No Bonzo's Staff in your hotbar"));
            return false;
        }
        savedSlot = p.getInventory().getSelectedSlot();
        savedYaw = p.getYRot();
        savedPitch = p.getXRot();
        p.getInventory().setSelectedSlot(slot);
        return true;
    }

    private static int findStaff(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getHoverName().getString().contains("Bonzo's Staff")) {
                return i;
            }
        }
        return -1;
    }
}
