package dev.flawzer.addons.feature.dungeons;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.AutoBonzo;
import dev.flawzer.addons.util.ClickUtils;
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
 * Superboom triggerbot: when the crosshair is on a target, or on a block close enough to one, right-click it with
 * Superboom TNT. Targets, each switched on its own: the F7 P3 gates (positions from NoammAddons' Gate Highlight, a gate
 * counting as standing while its marker block is cracked or infested stone bricks), cracked walls (cracked stone bricks,
 * in a dungeon), and blocks you mark with {@code /fs boom add}.
 *
 * <p>No 0-tick swaps. If the TNT is not in your hand and Auto swap is on: swap to it, right-click it the next tick at
 * the earliest, and (with Swap back on) swap back the tick after that; with Swap back off the hand stays on the TNT.
 * With Auto swap off it never touches your hotbar and only fires while you hold the TNT. The right-click is vanilla's own (one click handed to the use key), so it hits whatever the
 * crosshair is on, exactly as your mouse would. One boom per look: after it fires, it waits for the crosshair to leave
 * every target, and a second, before it can fire again.
 */
public final class Superboom {
    /** Hypixel's SkyBlock item ID for Superboom TNT. */
    static final String ITEM_ID = "SUPERBOOM_TNT";
    private static final int COOLDOWN_TICKS = 20;
    private static final int MARK_COLOR = 0xFFFF5555;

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
    private static long swapTick;
    private static long useTick;
    /** False after a boom until the crosshair has left every target. */
    private static boolean armed = true;
    private static long readyAt;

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
                boolean onTarget = onTarget(mc);
                if (!onTarget) {
                    armed = true;
                    return;
                }
                if (!armed || now < readyAt || Compat.screen(mc) != null || AutoBonzo.busy()) {
                    return;
                }
                if (DungeonBreaker.itemId(p.getMainHandItem()).equals(ITEM_ID)) {
                    // Already in hand: no swap at all, just the right-click.
                    fire(mc, now);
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
                p.getInventory().setSelectedSlot(slot);
                swapTick = now;
                useTick = -1;
                stage = Stage.USE;
            }
            case USE -> {
                // Never in the tick of the swap: the swap went out then, the right-click goes out now.
                if (now <= swapTick) {
                    return;
                }
                if (onTarget(mc) && Compat.screen(mc) == null && DungeonBreaker.itemId(p.getMainHandItem()).equals(ITEM_ID)) {
                    fire(mc, now);
                }
                // Swap back off: the hand stays on the TNT.
                stage = FlawzerConfig.INSTANCE.superboomSwapBack ? Stage.RESTORE : Stage.IDLE;
            }
            case RESTORE -> {
                // Never in the tick of the right-click: the old slot comes back from the next tick on.
                if (now <= Math.max(swapTick, useTick)) {
                    return;
                }
                p.getInventory().setSelectedSlot(savedSlot);
                stage = Stage.IDLE;
            }
        }
    }

    private static void fire(Minecraft mc, long now) {
        ClickUtils.clickUse(mc);
        useTick = now;
        armed = false;
        readyAt = now + COOLDOWN_TICKS;
    }

    /** Whether the crosshair is on a target block, or on a block within range of one. */
    static boolean onTarget(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.superboom || !(mc.hitResult instanceof BlockHitResult hr) || hr.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockPos pos = hr.getBlockPos();
        int range = Math.max(0, Math.min(3, c.superboomRange));
        boolean dungeon = SkyblockState.isInDungeon();
        if (c.superboomGates && dungeon && nearGate(mc.level, pos, range)) {
            return true;
        }
        if (c.superboomCrackedWalls && dungeon && nearBlock(mc.level, pos, range, Blocks.CRACKED_STONE_BRICKS)) {
            return true;
        }
        if (c.superboomMarked) {
            for (Spot s : c.superboomBlocks) {
                if (within(s.pos(), pos, range)) {
                    return true;
                }
            }
        }
        return false;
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

    private static boolean nearBlock(ClientLevel level, BlockPos pos, int range, Block block) {
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-range, -range, -range), pos.offset(range, range, range))) {
            if (level.getBlockState(near).is(block)) {
                return true;
            }
        }
        return false;
    }

    private static boolean within(BlockPos a, BlockPos b, int range) {
        return Math.abs(a.getX() - b.getX()) <= range && Math.abs(a.getY() - b.getY()) <= range
            && Math.abs(a.getZ() - b.getZ()) <= range;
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
                WorldBoxes.draw(new AABB(s.pos()).inflate(0.005), MARK_COLOR);
            }
        }
    }

    // ----------------------------------------------------------------------------------------------- commands

    /** {@code boom add | remove | list | clear}, attached under /fs and /flawzer. */
    public static LiteralArgumentBuilder<FabricClientCommandSource> boomCommand() {
        return Compat.literal("boom")
            .executes(ctx -> help(ctx.getSource()))
            .then(Compat.literal("add").executes(ctx -> add(ctx.getSource())))
            .then(Compat.literal("remove").executes(ctx -> remove(ctx.getSource())))
            .then(Compat.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Compat.literal("clear").executes(ctx -> clear(ctx.getSource())));
    }

    private static int help(FabricClientCommandSource src) {
        msg(src, "Superboom marked blocks (" + FlawzerConfig.INSTANCE.superboomBlocks.size() + "):");
        msg(src, " /fs boom add §7- mark the block you look at");
        msg(src, " /fs boom remove §7- unmark the block you look at");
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

    private static int list(FabricClientCommandSource src) {
        List<Spot> spots = FlawzerConfig.INSTANCE.superboomBlocks;
        msg(src, spots.size() + " marked block(s):");
        for (Spot s : spots) {
            msg(src, String.format(Locale.ROOT, " %d %d %d", s.x, s.y, s.z));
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
