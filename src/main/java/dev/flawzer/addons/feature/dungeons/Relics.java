package dev.flawzer.addons.feature.dungeons;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.ClickUtils;
import dev.flawzer.addons.util.RotationUtils;
import dev.flawzer.addons.util.SkyblockState;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Relics (M7 / F7 phase 5), ported from kittycat (CC0). Everything here only runs after Maxor's opening line.
 *
 * <ul>
 *   <li>Relic aura: turns to a relic armor stand within 4.5 blocks and right-clicks it once in reach.</li>
 *   <li>Cauldron triggerbot: after you pick up your relic, right-clicks once when your crosshair is on its cauldron.</li>
 *   <li>Cauldron aura: within 6 blocks of the cauldron for the relic in your hand, turns to it and right-clicks it
 *   once in reach (turns the triggerbot off).</li>
 *   <li>Relic look: on picking up the orange or red relic, turns toward its cauldron and walks there.</li>
 *   <li>Render spawn box: the relic spawn spots, green when your 3-block crosshair ray reaches them.</li>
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

    /** True from "you picked the Corrupted ... Relic" until the cauldron triggerbot fires (or the world changes). */
    private static boolean active;

    private Relics() {
    }

    /** Ticks between aura clicks: vanilla's own delay while right-click is held. */
    private static final int CLICK_DELAY = 4;
    private static int clickCooldown;

    /** START_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        if (clickCooldown > 0) {
            clickCooldown--;
        }
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !c.relics || !SkyblockState.isInF7Boss()) {
            return;
        }
        HitResult hr = mc.hitResult;
        if (hr == null) {
            return;
        }

        // kittycat returns from the whole tick when one of these blocks finds nothing to do, which stopped the
        // cauldron aura from ever running while relic aura was on and no relic was in range. Here each one only
        // skips itself.
        if (hr instanceof BlockHitResult bhr && c.cauldronTriggerbot && !c.cauldronAura && active
            && hr.getType() != HitResult.Type.MISS) {
            BlockPos cauldron = heldRelicCauldron(player);
            if (cauldron != null && (bhr.getBlockPos().equals(cauldron) || bhr.getBlockPos().equals(cauldron.below()))) {
                ClickUtils.clickUse(mc);
                active = false;
            }
        }

        if (c.relicAura) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity instanceof ArmorStand stand && stand.distanceToSqr(player) < 20.25 && isRelic(stand)) {
                    aimAndClick(mc, stand.getBoundingBox().getCenter(),
                        hr instanceof EntityHitResult ehr && ehr.getEntity() == stand);
                    break;
                }
            }
        }

        if (c.cauldronAura) {
            BlockPos cauldron = heldRelicCauldron(player);
            if (cauldron != null && player.getEyePosition().distanceToSqr(Vec3.atLowerCornerOf(cauldron)) < 36.0) {
                aimAndClick(mc, Vec3.atCenterOf(cauldron), hr instanceof BlockHitResult bhr
                    && hr.getType() == HitResult.Type.BLOCK && bhr.getBlockPos().equals(cauldron));
            }
        }
    }

    /**
     * Turn to {@code target}, then right-click it the way the player does. kittycat sent the click straight at the
     * target whatever you were looking at, which GrimAC flags on every click (Hitboxes for the relic, RotationPlace
     * for the cauldron). Here the click only goes once the turn has finished and the crosshair has been on the target
     * for a whole tick, so the rotation the server last received already points at what is clicked.
     *
     * <p>{@code onTarget} is last tick's crosshair, from the same rotation that tick's movement packet carried. The
     * click itself is vanilla's: Minecraft picks again and right-clicks whatever the crosshair is on, within vanilla
     * reach (3 blocks for the relic, 4.5 for the cauldron).
     */
    private static void aimAndClick(Minecraft mc, Vec3 target, boolean onTarget) {
        if (Compat.screen(mc) != null || RotationUtils.isRotating()) {
            return;
        }
        if (onTarget) {
            if (clickCooldown == 0) {
                ClickUtils.clickUse(mc);
                clickCooldown = CLICK_DELAY;
            }
            return;
        }
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        RotationUtils.lookAt(target, RotationUtils.DEFAULT_PROFILE.withSpeed(
            (float) c.relicRotationSpeedMin, (float) c.relicRotationSpeedMax), false, 0f, 0f, null);
    }

    /** END_CLIENT_TICK: emits this tick's boxes. */
    public static void renderTick() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.relics || !c.relicRenderSpawnBox || !SkyblockState.isInF7Boss()) {
            return;
        }
        for (Relic relic : Relic.values()) {
            WorldBoxes.draw(relic.aabb, ClickUtils.canInteract(relic.aabb, 3.0) ? WorldBoxes.GREEN : WorldBoxes.RED);
        }
    }

    public static void handleChat(String unformatted) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!FlawzerConfig.INSTANCE.relics || player == null) {
            return;
        }
        if (unformatted.contains(player.getName().getString()) && unformatted.contains("picked the Corrupted")) {
            active = true;
        }
    }

    public static void onLevelChange() {
        active = false;
    }

    /** Called when the player right-clicks an entity (MultiPlayerGameModeMixin), including Relic aura's clicks. */
    public static void handleInteraction(Entity entity) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        // kittycat checked only the Relic look setting, so it also ran with the Relics feature switched off.
        if (!c.relics || !c.relicLook || !(entity instanceof ArmorStand stand) || !isRelic(stand)) {
            return;
        }
        String helmet = stand.getItemBySlot(EquipmentSlot.HEAD).getDisplayName().getString();
        Vec3 target;
        if (helmet.contains("Orange")) {
            target = new Vec3(58.0, 7.7, 42.8);
        } else if (helmet.contains("Red")) {
            target = new Vec3(51.0, 7.7, 42.8);
        } else {
            return;
        }
        RotationUtils.Profile profile = RotationUtils.DEFAULT_PROFILE.withSpeed(
            (float) c.relicRotationSpeedMin, (float) c.relicRotationSpeedMax);
        RotationUtils.lookAt(target, profile, true,
            randomOffset(c.relicYawOffsetMin, c.relicYawOffsetMax),
            randomOffset(c.relicPitchOffsetMin, c.relicPitchOffsetMax),
            () -> Minecraft.getInstance().options.keyUp.setDown(true));
    }

    private static boolean isRelic(ArmorStand stand) {
        return stand.getItemBySlot(EquipmentSlot.HEAD).getDisplayName().getString().contains("Relic");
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

    private static float randomOffset(double lower, double upper) {
        return lower < upper ? (float) ThreadLocalRandom.current().nextDouble(lower, upper) : (float) lower;
    }
}
