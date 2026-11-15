package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.WorldBoxes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Relics (M7 / F7 phase 5), ported from kittycat 1.0.0 for 26.1.2 (CC0), which has exactly two options.
 *
 * <ul>
 *   <li>Cauldron triggerbot: after "you picked the Corrupted ... Relic", right-clicks once when the crosshair is on
 *   that relic's cauldron (or the block under it).</li>
 *   <li>Render spawn box: after Necron's last line, the relic spawn spots, green when the 3-block crosshair ray
 *   reaches them.</li>
 * </ul>
 */
public final class Relics {
    private enum Relic {
        GREEN("Corrupted Green Relic", new BlockPos(49, 7, 44), new AABB(20.914, 6.726, 94.914, 21.086, 6.898, 95.086)),
        PURPLE("Corrupted Purple Relic", new BlockPos(54, 7, 41), new AABB(56.914, 8.726, 132.914, 57.086, 8.898, 133.086)),
        BLUE("Corrupted Blue Relic", new BlockPos(59, 7, 44), new AABB(91.914, 6.726, 94.914, 92.086, 6.898, 95.086)),
        ORANGE("Corrupted Orange Relic", new BlockPos(57, 7, 42), new AABB(92.914, 6.726, 56.914, 93.086, 6.898, 57.086)),
        RED("Corrupted Red Relic", new BlockPos(51, 7, 42), new AABB(20.914, 6.726, 59.914, 21.086, 6.898, 60.086));

        final String hoverName;
        final BlockPos cauldronPos;
        final AABB aabb;

        Relic(String hoverName, BlockPos cauldronPos, AABB aabb) {
            this.hoverName = hoverName;
            this.cauldronPos = cauldronPos;
            this.aabb = aabb;
        }
    }

    /** True from "you picked the Corrupted ... Relic" until the triggerbot fires or the world changes. */
    private static boolean active;
    /** True from Necron's "All this, for nothing..." until the world changes. */
    private static boolean render;

    private Relics() {
    }

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (mc.player == null || !active || !c.relics || !c.cauldronTriggerbot) {
            return;
        }
        BlockPos cauldron = heldRelicCauldron(mc.player);
        if (cauldron == null) {
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hr)) {
            return;
        }
        if (hr.getType() == HitResult.Type.MISS) {
            return;
        }
        if (hr.getBlockPos().equals(cauldron) || hr.getBlockPos().equals(cauldron.below())) {
            ClickUtils.clickUse(mc);
            active = false;
        }
    }

    /** END_CLIENT_TICK: emits this tick's boxes. */
    public static void renderTick() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.relics || !c.relicRenderSpawnBox || !render) {
            return;
        }
        for (Relic relic : Relic.values()) {
            WorldBoxes.draw(relic.aabb, ClickUtils.canInteract(relic.aabb, 3.0) ? WorldBoxes.GREEN : WorldBoxes.RED);
        }
    }

    public static void handleChat(String unformatted) {
        if (!FlawzerConfig.INSTANCE.relics) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (unformatted.contains(player.getName().getString()) && unformatted.contains("picked the Corrupted")) {
            active = true;
        } else if (unformatted.contains("[BOSS] Necron: All this, for nothing...")) {
            render = true;
        }
    }

    public static void onLevelChange() {
        active = false;
        render = false;
    }

    private static BlockPos heldRelicCauldron(LocalPlayer player) {
        String held = player.getMainHandItem().getHoverName().getString();
        for (Relic relic : Relic.values()) {
            if (relic.hoverName.equals(held)) {
                return relic.cauldronPos;
            }
        }
        return null;
    }
}
