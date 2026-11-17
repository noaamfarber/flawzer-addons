package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.Schedule;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Lever Triggerbot, kittycat 1.0.0 for 26.1.2 (CC0), line for line: on START_CLIENT_TICK, with no screen open, if the
 * crosshair is on an F7 gate or device lever whose shape is within 4.5 blocks, right-click it once and leave that lever
 * alone until kittycat's scheduler lets it go 20 ticks later (on the 21st tick).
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

    private static final List<BlockPos> clicked = new ArrayList<>();

    private LeverTriggerbot() {
    }

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.leverTriggerbot || Compat.screen(mc) != null || mc.player == null) {
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hitResult)) {
            return;
        }
        if (mc.level == null || mc.level.getBlockState(hitResult.getBlockPos()) == null) {
            return;
        }
        VoxelShape shape = mc.level.getBlockState(hitResult.getBlockPos()).getShape(mc.level, hitResult.getBlockPos());
        if (shape.isEmpty() || !ClickUtils.canInteract(shape.bounds().move(hitResult.getBlockPos()), 4.5)) {
            return;
        }

        if (c.leverForGate && GATE_LEVERS.contains(hitResult.getBlockPos()) && !clicked.contains(hitResult.getBlockPos())) {
            ClickUtils.clickUse(mc);
            clicked.add(hitResult.getBlockPos());
            Schedule.schedule(20, () -> clicked.remove(hitResult.getBlockPos()));
        }
        if (c.leverForDevice && DEVICE_LEVERS.contains(hitResult.getBlockPos()) && !clicked.contains(hitResult.getBlockPos())) {
            ClickUtils.clickUse(mc);
            clicked.add(hitResult.getBlockPos());
            Schedule.schedule(20, () -> clicked.remove(hitResult.getBlockPos()));
        }
    }
}
