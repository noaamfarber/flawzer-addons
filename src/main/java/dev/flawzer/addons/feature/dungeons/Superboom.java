package dev.flawzer.addons.feature.dungeons;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.AutoBonzo;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.DungeonRun;
import dev.flawzer.addons.util.SkyblockState;
import dev.flawzer.addons.util.Ticks;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Superboom triggerbot: when the crosshair is on a target, or on a block close enough to one, left-click it with
 * Superboom TNT. Targets, each switched on its own: the F7 P3 gates (positions from NoammAddons' Gate Highlight, a gate
 * counting as standing while its marker block is cracked or infested stone bricks), cracked walls (cracked stone bricks
 * at least 2 x 2, during a dungeon's clear only), and blocks you mark with {@code /fs boom add}.
 *
 * <p>No 0-tick swaps. If the TNT is not in your hand and Auto swap is on: swap to it, left-click with it Swap delay
 * ticks later (1 at the least), and (with Swap back on) swap back Swap back delay ticks after that (1 at the least,
 * and not if you changed slot yourself meanwhile); with Swap back off the hand
 * stays on the TNT. With Auto swap off it never touches your hotbar and only fires while you hold the TNT. The
 * left-click is vanilla's own (one click handed to the attack key), so it hits whatever the crosshair is on, exactly
 * as your mouse would. One boom per look: after it fires, it waits for the crosshair to leave every target, and a
 * second (five seconds after a gate), before it can fire again.
 */
public final class Superboom {
    /** Hypixel's SkyBlock item ID for Superboom TNT. */
    static final String ITEM_ID = "SUPERBOOM_TNT";
    private static final int COOLDOWN_TICKS = 20;
    /** After a gate: no new try at a gate for 5 s, aimed at again or not. */
    private static final int GATE_COOLDOWN_TICKS = 100;

    /** What the crosshair is on. */
    enum Target { NONE, GATE, CRACKED_WALL, MARKED }
    private static final int MARK_COLOR = 0xFFFF5555;
    private static final int MARK_OFF_COLOR = 0xFF888888;

    /** A P3 gate: the block that shows whether it stands, and its wall. */
    private record Gate(BlockPos marker, AABB wall) {
    }

    /** NoammAddons' Gate Highlight, F7 P3 sections 1 to 3. */
    private static final List<Gate> GATES = List.of(
        new Gate(new BlockPos(103, 134, 123), new AABB(95, 114, 122, 106, 134, 124)),
        new Gate(new BlockPos(17, 134, 135), new AABB(18, 114, 127, 19, 134, 138)),
        new Gate(new BlockPos(5, 134, 49), new AABB(14, 114, 51, 1, 134, 49)));

    /** A block marked with /fs boom add. */
    public static class Spot {
        public int x;
        public int y;
        public int z;
        /** Off: kept in the list and drawn grey, but never fired at (/fs boom toggle). */
        public boolean enabled = true;

        public Spot() {
        }

        Spot(BlockPos pos) {
            this.x = pos.getX();
            this.y = pos.getY();
            this.z = pos.getZ();
        }

        BlockPos pos() {
            return new BlockPos(this.x, this.y, this.z);
        }
    }

    private enum Stage { IDLE, USE, RESTORE }

    private static Stage stage = Stage.IDLE;
    private static int savedSlot;
    /** The TNT's slot after our swap: if you leave it yourself, there is nothing to swap back. */
    private static int tntSlot;
    private static long swapTick;
    private static long useTick;
    /** False after a boom until the crosshair has left every target. */
    private static boolean armed = true;
    private static long readyAt;
    private static long gateReadyAt;
    /** The target the current swap is for. */
    private static Target pending = Target.NONE;

    private Superboom() {
    }

    /** True while a swap is in progress (so Auto Bonzo does not start its own). */
    public static boolean busy() {
        return stage != Stage.IDLE;
    }

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) {
            stage = Stage.IDLE;
            return;
        }
        long now = Ticks.now();
        switch (stage) {
            case IDLE -> {
                Target target = target(mc);
                if (target == Target.NONE) {
                    armed = true;
                    return;
                }
                if (!armed || now < readyAt || (target == Target.GATE && now < gateReadyAt) || Compat.screen(mc) != null
                    || AutoBonzo.busy()) {
                    return;
                }
                if (DungeonBreaker.itemId(p.getMainHandItem()).equals(ITEM_ID)) {
                    // Already in hand: no swap at all, just the left-click.
                    fire(mc, now, target);
                    return;
                }
                // Auto swap off: only ever with the TNT already in hand.
                if (!FlawzerConfig.INSTANCE.superboomAutoSwap) {
                    return;
                }
                int slot = findTnt(p);
                if (slot < 0) {
                    return;
                }
                savedSlot = p.getInventory().getSelectedSlot();
                tntSlot = slot;
                dev.flawzer.addons.util.FsmActions.mark();
                p.getInventory().setSelectedSlot(slot);
                swapTick = now;
                useTick = -1;
                pending = target;
                stage = Stage.USE;
            }
            case USE -> {
                // Never in the tick of the swap: Swap delay ticks later, 1 at the least.
                if (now < swapTick + Math.max(1, FlawzerConfig.INSTANCE.superboomSwapDelay)) {
                    return;
                }
                Target target = target(mc);
                if (target != Target.NONE && Compat.screen(mc) == null
                    && DungeonBreaker.itemId(p.getMainHandItem()).equals(ITEM_ID)) {
                    fire(mc, now, target);
                }
                // Swap back off: the hand stays on the TNT.
                stage = FlawzerConfig.INSTANCE.superboomSwapBack ? Stage.RESTORE : Stage.IDLE;
            }
            case RESTORE -> {
                if (p.getInventory().getSelectedSlot() != tntSlot) {
                    // You changed slot yourself: yours now, nothing to swap back.
                    stage = Stage.IDLE;
                    return;
                }
                // Never in the tick of the left-click: Swap back delay ticks after it (1 at the least).
                if (now < Math.max(swapTick, useTick) + Math.max(1, FlawzerConfig.INSTANCE.superboomSwapBackDelay)) {
                    return;
                }
                dev.flawzer.addons.util.FsmActions.mark();
                p.getInventory().setSelectedSlot(savedSlot);
                stage = Stage.IDLE;
            }
        }
    }

    private static void fire(Minecraft mc, long now, Target target) {
        ClickUtils.clickAttack(mc);
        useTick = now;
        armed = false;
        readyAt = now + COOLDOWN_TICKS;
        if (target == Target.GATE) {
            gateReadyAt = now + GATE_COOLDOWN_TICKS;
        }
    }

    /** What target the crosshair is on (or on a block within range of), gates first. */
    static Target target(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.superboom || !(mc.hitResult instanceof BlockHitResult hr) || hr.getType() != HitResult.Type.BLOCK) {
            return Target.NONE;
        }
        BlockPos pos = hr.getBlockPos();
        int range = Math.max(0, Math.min(3, c.superboomRange));
        boolean dungeon = SkyblockState.isInDungeon();
        if (c.superboomGates && dungeon && nearGate(mc.level, pos, range)) {
            return Target.GATE;
        }
        if (c.superboomCrackedWalls && dungeon && DungeonRun.inClear() && nearCrackedWall(mc.level, pos, range)) {
            return Target.CRACKED_WALL;
        }
        if (c.superboomMarked) {
            // Only the marked block itself (Range is for gates and cracked walls), and only while it is on.
            for (Spot s : c.superboomBlocks) {
                if (s.enabled && s.x == pos.getX() && s.y == pos.getY() && s.z == pos.getZ()) {
                    return Target.MARKED;
                }
            }
        }
        return Target.NONE;
    }

    private static boolean nearGate(ClientLevel level, BlockPos pos, int range) {
        Vec3 centre = Vec3.atCenterOf(pos);
        for (Gate gate : GATES) {
            Block marker = level.getBlockState(gate.marker()).getBlock();
            boolean standing = marker == Blocks.CRACKED_STONE_BRICKS || marker == Blocks.INFESTED_STONE_BRICKS;
            if (standing && gate.wall().inflate(0.5 + range).contains(centre)) {
                return true;
            }
        }
        return false;
    }

    /** A cracked stone brick within range that is part of a cracked wall at least 2 x 2. */
    private static boolean nearCrackedWall(ClientLevel level, BlockPos pos, int range) {
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-range, -range, -range), pos.offset(range, range, range))) {
            if (cracked(level, near) && inTwoByTwo(level, near)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code pos} is one corner of an upright 2 x 2 square of cracked stone bricks, across x or across z. */
    private static boolean inTwoByTwo(ClientLevel level, BlockPos pos) {
        for (int[] across : new int[][]{{1, 0}, {0, 1}}) {
            for (int a = -1; a <= 0; a++) {
                for (int up = -1; up <= 0; up++) {
                    BlockPos corner = pos.offset(across[0] * a, up, across[1] * a);
                    if (cracked(level, corner) && cracked(level, corner.above())
                        && cracked(level, corner.offset(across[0], 0, across[1]))
                        && cracked(level, corner.offset(across[0], 1, across[1]))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean cracked(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(Blocks.CRACKED_STONE_BRICKS);
    }

    private static int findTnt(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            if (DungeonBreaker.itemId(p.getInventory().getItem(i)).equals(ITEM_ID)) {
                return i;
            }
        }
        return -1;
    }

    /** END_CLIENT_TICK: the marked blocks, while marked blocks are on. Drawing only. */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.superboom || !c.superboomMarked || mc.player == null) {
            return;
        }
        for (Spot s : c.superboomBlocks) {
            if (mc.player.distanceToSqr(s.x + 0.5, s.y + 0.5, s.z + 0.5) <= 64 * 64) {
                WorldBoxes.draw(new AABB(s.pos()).inflate(0.005), s.enabled ? MARK_COLOR : MARK_OFF_COLOR);
            }
        }
    }

    // ----------------------------------------------------------------------------------------------- commands

    /** {@code boom add | remove | toggle | list | clear}, attached under /fs. */
    public static LiteralArgumentBuilder<FabricClientCommandSource> boomCommand() {
        return Compat.literal("boom")
            .executes(ctx -> help(ctx.getSource()))
            .then(Compat.literal("add").executes(ctx -> add(ctx.getSource())))
            .then(Compat.literal("remove").executes(ctx -> remove(ctx.getSource())))
            .then(Compat.literal("toggle").executes(ctx -> toggle(ctx.getSource())))
            .then(Compat.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Compat.literal("clear").executes(ctx -> clear(ctx.getSource())));
    }

    private static int help(FabricClientCommandSource src) {
        msg(src, "Superboom marked blocks (" + FlawzerConfig.INSTANCE.superboomBlocks.size() + "):");
        msg(src, " /fs boom add §7- mark the block you look at");
        msg(src, " /fs boom remove §7- unmark the block you look at");
        msg(src, " /fs boom toggle §7- turn the marked block you look at on or off (off: grey, never fired at)");
        msg(src, " /fs boom list | clear");
        return 1;
    }

    private static int add(FabricClientCommandSource src) {
        BlockPos pos = targeted(src);
        if (pos == null) {
            return 0;
        }
        if (find(pos) != null) {
            msg(src, pos.toShortString() + " is already marked");
            return 0;
        }
        FlawzerConfig.INSTANCE.superboomBlocks.add(new Spot(pos));
        FlawzerConfig.save();
        msg(src, "Marked " + pos.toShortString() + " for Superboom");
        return 1;
    }

    private static int remove(FabricClientCommandSource src) {
        BlockPos pos = targeted(src);
        if (pos == null) {
            return 0;
        }
        Spot existing = find(pos);
        if (existing == null) {
            msg(src, "§c" + pos.toShortString() + " is not marked");
            return 0;
        }
        FlawzerConfig.INSTANCE.superboomBlocks.remove(existing);
        FlawzerConfig.save();
        msg(src, "Unmarked " + pos.toShortString());
        return 1;
    }

    private static int toggle(FabricClientCommandSource src) {
        BlockPos pos = targeted(src);
        if (pos == null) {
            return 0;
        }
        Spot existing = find(pos);
        if (existing == null) {
            msg(src, "§c" + pos.toShortString() + " is not marked");
            return 0;
        }
        existing.enabled = !existing.enabled;
        FlawzerConfig.save();
        msg(src, pos.toShortString() + " is now " + (existing.enabled ? "§aon" : "§7off"));
        return 1;
    }

    private static int list(FabricClientCommandSource src) {
        List<Spot> spots = FlawzerConfig.INSTANCE.superboomBlocks;
        msg(src, spots.size() + " marked block(s):");
        for (Spot s : spots) {
            msg(src, String.format(Locale.ROOT, " %d %d %d%s", s.x, s.y, s.z, s.enabled ? "" : " §7off"));
        }
        return 1;
    }

    private static int clear(FabricClientCommandSource src) {
        int n = FlawzerConfig.INSTANCE.superboomBlocks.size();
        FlawzerConfig.INSTANCE.superboomBlocks.clear();
        FlawzerConfig.save();
        msg(src, "Removed all " + n + " marked block(s)");
        return 1;
    }

    private static Spot find(BlockPos pos) {
        for (Spot s : FlawzerConfig.INSTANCE.superboomBlocks) {
            if (s.x == pos.getX() && s.y == pos.getY() && s.z == pos.getZ()) {
                return s;
            }
        }
        return null;
    }

    private static BlockPos targeted(FabricClientCommandSource src) {
        if (Minecraft.getInstance().hitResult instanceof BlockHitResult hr && hr.getType() == HitResult.Type.BLOCK) {
            return hr.getBlockPos().immutable();
        }
        msg(src, "§cLook at a block first");
        return null;
    }

    private static void msg(FabricClientCommandSource src, String text) {
        src.sendFeedback(Component.literal("§b[FS] §f" + text));
    }
}
