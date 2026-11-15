package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Lever Triggerbot, ported from kittycat (CC0): right-clicks an F7 gate or device lever the moment the crosshair is on
 * it and it is within reach, then leaves that lever alone for a second.
 */
public final class LeverTriggerbot {
    private static final List<BlockPos> GATE_LEVERS = List.of(
        new BlockPos(106, 124, 113),
        new BlockPos(94, 124, 113),
        new BlockPos(23, 132, 138),
        new BlockPos(27, 124, 127),
        new BlockPos(2, 122, 55),
        new BlockPos(14, 122, 55),
        new BlockPos(84, 121, 34),
        new BlockPos(86, 128, 46));

    private static final List<BlockPos> DEVICE_LEVERS = List.of(
        new BlockPos(62, 133, 142),
        new BlockPos(58, 133, 142),
        new BlockPos(60, 134, 142),
        new BlockPos(60, 135, 142),
        new BlockPos(62, 136, 142),
        new BlockPos(58, 136, 142));

    /** Ticks before a clicked lever may be clicked again (kittycat's schedule(20) fires on the 21st tick). */
    private static final int COOLDOWN_TICKS = 21;
    private static final Map<BlockPos, Integer> clicked = new HashMap<>();

    private LeverTriggerbot() {
    }

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        clicked.replaceAll((pos, ticks) -> ticks - 1);
        clicked.values().removeIf(ticks -> ticks <= 0);

        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.leverTriggerbot || Compat.screen(mc) != null || mc.player == null || mc.level == null) {
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hr)) {
            return;
        }
        BlockPos pos = hr.getBlockPos();
        VoxelShape shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        if (shape.isEmpty() || !ClickUtils.canInteract(shape.bounds().move(pos.getX(), pos.getY(), pos.getZ()), 4.5)) {
            return;
        }
        boolean wanted = (c.leverForGate && GATE_LEVERS.contains(pos)) || (c.leverForDevice && DEVICE_LEVERS.contains(pos));
        if (wanted && !clicked.containsKey(pos)) {
            ClickUtils.clickUse(mc);
            clicked.put(pos.immutable(), COOLDOWN_TICKS);
        }
    }
}
