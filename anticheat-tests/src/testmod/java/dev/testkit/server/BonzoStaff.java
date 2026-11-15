package dev.testkit.server;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * A stand-in for Hypixel SkyBlock's Bonzo's Staff, so Flawzer's AutoBonzo can be tested against the bounce it
 * exists for.
 *
 * <p>The staff fires a projectile along the player's aim. Where it hits a block it explodes, and the blast throws
 * anyone close enough AWAY FROM THE IMPACT POINT, plus an upward kick. So a player running forward and shooting at
 * their feet is thrown forward, because by the time it explodes they are already past where it landed; shooting
 * further ahead puts the blast in front of them (thrown backwards) or out of range (nothing).
 *
 * <p>The velocity comes from the SERVER, as it does on Hypixel, which is what the anticheat has to accept.
 *
 * <p>Source: the SkyBlock wiki (hypixelskyblock.minecraft.wiki/w/Bonzo's_Staff, read 2026-11-08) says the staff
 * shoots slow-moving balloons that explode on contact with blocks and mobs, damaging mobs within 2 blocks, and that
 * a wielder within range is launched "up to 1.7 blocks upwards and 8 blocks backwards". {@link #UP} and
 * {@link #HORIZONTAL} are solved from those two numbers with vanilla air physics (gravity 0.08, drag 0.98 vertical
 * and 0.91 horizontal): 0.5 up peaks at 1.71 blocks, and 1.0 sideways covers 8.1 blocks in the 14 ticks aloft.
 *
 * <p>NOT stated anywhere found, so guessed: the balloon's speed, the self-knockback range (taken as the 2-block
 * damage radius), and whether the push weakens with distance (taken as always the full "up to" amount).
 */
public class BonzoStaff implements DedicatedServerModInitializer {

    /** Balloon speed, blocks/tick ("slow-moving"; the exact speed is a guess). */
    static final double PROJECTILE_SPEED = 1.0;
    /** How far the balloon can fly before it is gone without hitting anything. */
    static final double PROJECTILE_RANGE = 30;
    /** Self-knockback range, blocks from the impact point to the player's feet (wiki: 2-block explosion). */
    static final double BLAST_RADIUS = 2.0;
    /** Horizontal push away from the impact point, blocks/tick: 8 blocks of travel (wiki). */
    static final double HORIZONTAL = 1.0;
    /** Upward push, blocks/tick: a 1.7-block rise (wiki). */
    static final double UP = 0.5;

    private record Pending(ServerPlayer player, Vec3 impact, int[] ticksLeft) {}

    private static final List<Pending> PENDING = new ArrayList<>();

    @Override
    public void onInitializeServer() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
            if (stack.isEmpty() || !stack.getHoverName().getString().contains("Bonzo's Staff")) {
                return InteractionResult.PASS;
            }
            Vec3 eye = sp.getEyePosition();
            Vec3 end = eye.add(sp.getViewVector(1f).scale(PROJECTILE_RANGE));
            BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, sp));
            String who = sp.getGameProfile().name();
            if (hit.getType() != HitResult.Type.BLOCK) {
                System.out.printf(Locale.ROOT, "[testkit] bonzo shot %s pitch %.1f hit nothing%n", who, sp.getXRot());
                return InteractionResult.PASS;
            }
            Vec3 impact = hit.getLocation();
            int flight = Math.max(1, (int) Math.ceil(eye.distanceTo(impact) / PROJECTILE_SPEED));
            System.out.printf(Locale.ROOT, "[testkit] bonzo shot %s pitch %.1f lands at (%.2f, %.2f, %.2f) in %d tick(s)%n",
                    who, sp.getXRot(), impact.x, impact.y, impact.z, flight);
            PENDING.add(new Pending(sp, impact, new int[]{flight}));
            return InteractionResult.PASS;
        });
        ServerTickEvents.END_SERVER_TICK.register(BonzoStaff::tick);
    }

    private static void tick(MinecraftServer server) {
        for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (--p.ticksLeft()[0] > 0) {
                continue;
            }
            it.remove();
            ServerPlayer player = p.player();
            if (player.isRemoved() || player.connection == null) {
                continue;
            }
            Vec3 feet = player.position();
            String who = player.getGameProfile().name();
            double distance = feet.distanceTo(p.impact());
            if (distance > BLAST_RADIUS) {
                System.out.printf(Locale.ROOT, "[testkit] bonzo blast %.2f blocks from %s: out of range%n", distance, who);
                continue;
            }
            // Away from the impact point, flattened: the blast decides the direction, not where the player faces.
            Vec3 away = new Vec3(feet.x - p.impact().x, 0, feet.z - p.impact().z);
            Vec3 horizontal = away.lengthSqr() < 1.0E-4 ? Vec3.ZERO : away.normalize().scale(HORIZONTAL);
            Vec3 velocity = new Vec3(horizontal.x, UP, horizontal.z);
            player.connection.send(new ClientboundSetEntityMotionPacket(player.getId(), velocity));
            System.out.printf(Locale.ROOT, "[testkit] bonzo bounce %s %.2f blocks from the blast (%.2f, %.2f, %.2f)%n",
                    who, distance, velocity.x, velocity.y, velocity.z);
        }
    }
}
