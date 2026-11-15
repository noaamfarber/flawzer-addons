package dev.testkit.gametest;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

import java.util.Locale;

/**
 * The dungeon features ported from kittycat, against GrimAC.
 *
 * <p>Every scenario first proves the feature did what it is for (the packet it sends, counted on the wire, and
 * where the server can say so, the server's own state), with a control where the feature is off, then runs the
 * positive control. A clean result here is a statement about GrimAC only: Hypixel's Watchdog leaves no verbose
 * and can still act on reaction time, regularity or anything else Grim allows.
 *
 * <p>Run them all:  {@code ./gradlew runClientGameTest -Pscenario=flawzer-grim}
 */
public class FlawzerGrimTests implements FabricClientGameTest {
    private static final String MAXOR = "tellraw @a \"[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!\"";
    private static final String GIVE_RED_RELIC =
        "item replace entity @p weapon.mainhand with minecraft:player_head[custom_name=\"Corrupted Red Relic\"]";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        each(() -> leverTriggerbot(ctx));
        each(() -> terminalTriggerbot(ctx));
        each(() -> relicAura(ctx));
        each(() -> cauldronAura(ctx));
        each(() -> cauldronTriggerbot(ctx));
        each(() -> relicLook(ctx));
        ctx.runOnClient(mc -> allOff());
    }

    private static void each(Runnable scenario) {
        try {
            scenario.run();
        } catch (AssertionError | RuntimeException failure) {
            SuiteVerdict.fail(FlawzerGrimTests.class.getSimpleName(), failure);
        }
    }

    // ------------------------------------------------------------------------------------- lever triggerbot

    /**
     * The F7 gate lever at (106, 124, 113), with the player spawned already looking at it (a teleport sets the
     * look, so no rotation of ours is judged). Held for 40 ticks: kittycat re-clicks a lever it is still looking
     * at once its one-second cooldown ends, so two clicks are expected.
     */
    private void leverTriggerbot(ClientGameTestContext ctx) {
        BlockPos lever = new BlockPos(106, 124, 113);
        Scenario.run(ctx, "91-flawzer-grim-lever",
                (server, s) -> TestMap.on(server)
                        .platform(106, 123, 111, 7)
                        .walls(3)
                        .fill(106, 124, 114, 106, 124, 114, "stone")
                        .command("forceload add 99 104 113 118")
                        .command("setblock 106 124 113 minecraft:lever[face=wall,facing=north,powered=false]")
                        .survival()
                        .clearInventory()
                        .spawn(106.5, 111.5, 0f, 25.96f)
                        .build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                            ? b.getBlockPos().toShortString() + " " + mc.level.getBlockState(b.getBlockPos()).getBlock()
                            : String.valueOf(mc.hitResult));
                    s.log("crosshair on " + target);
                    check(s, target.startsWith("106, 124, 113") && target.contains("lever"),
                            "premise: the crosshair is not on the gate lever but on " + target);

                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.waitTicks(20);
                    int off = PacketTrace.sent("use_item_on");
                    check(s, off == 0, "control: " + off + " use_item_on with the triggerbot off");

                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.leverForGate = true;
                        FlawzerConfig.INSTANCE.leverTriggerbot = true;
                    });
                    int flippedAt = -1;
                    for (int t = 1; t <= 40; t++) {
                        ctx.waitTick();
                        if (flippedAt < 0 && ctx.computeOnClient(mc -> mc.level.getBlockState(lever)
                                .getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED))) {
                            flippedAt = t;
                        }
                    }
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.leverTriggerbot = false);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    int clicks = PacketTrace.sent("use_item_on");
                    server.command("execute if block 106 124 113 minecraft:lever run say FLZ_LEVER_PRESENT");
                    server.sync(10);
                    s.log("triggerbot on 40 ticks: " + clicks + " use_item_on, client saw the lever powered at tick "
                            + flippedAt + ", lever still in place: " + (server.countSince("FLZ_LEVER_PRESENT") > 0));
                    check(s, flippedAt > 0 && flippedAt <= 3, "the lever did not flip within 3 ticks (tick " + flippedAt + ")");
                    check(s, clicks == 2, "expected 2 clicks in 40 ticks (one, then one after the 21-tick cooldown), got " + clicks);
                    s.assertDetectorWorks();
                });
    }

    // ---------------------------------------------------------------------------------- terminal triggerbot

    /** An "Inactive Terminal" armor stand two blocks ahead; the triggerbot opens it once and only once. */
    private void terminalTriggerbot(ClientGameTestContext ctx) {
        Scenario.run(ctx, "92-flawzer-grim-terminal",
                (server, s) -> TestMap.on(server)
                        .platform(8)
                        .walls(3)
                        .survival()
                        .clearInventory()
                        .command("summon minecraft:armor_stand 0.5 151 2.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b,Invulnerable:1b}")
                        .spawn(0.5, 0.5, 0f)
                        .build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult e
                            ? e.getEntity().getName().getString() : String.valueOf(mc.hitResult.getType()));
                    check(s, target.equals("Inactive Terminal"), "premise: the crosshair is on " + target);

                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.waitTicks(20);
                    int off = PacketTrace.sent("interact");
                    check(s, off == 0, "control: " + off + " interact with the triggerbot off");

                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.terminalTriggerbot = true;
                        FlawzerConfig.INSTANCE.terminalShowHitbox = true;
                        FlawzerConfig.INSTANCE.terminals = true;
                    });
                    ctx.waitTicks(40);
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.terminals = false);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    int clicks = PacketTrace.sent("interact");
                    s.log("triggerbot on 40 ticks, crosshair on one terminal: " + clicks + " interact");
                    if (clicks != 1) {
                        PacketTrace.lines().stream().filter(l -> l.contains(">  ") || l.contains("interact")).limit(30).forEach(s::log);
                    }
                    check(s, clicks == 1, "expected exactly 1 interact, got " + clicks);
                    s.assertDetectorWorks();
                });
    }

    // ------------------------------------------------------------------------------------------ relic aura

    /**
     * A relic armor stand two blocks <b>behind</b> the player, which keeps its head (DisabledSlots), so the aura
     * turns round to it and then keeps clicking it, every 4 ticks, for the rest of 40 ticks: the worst case. On
     * Hypixel the stand goes after the first click.
     */
    private void relicAura(ClientGameTestContext ctx) {
        Scenario.run(ctx, "93-flawzer-grim-relic-aura",
                (server, s) -> TestMap.on(server)
                        .platform(8)
                        .walls(3)
                        .survival()
                        .clearInventory()
                        .command("summon minecraft:armor_stand 0.5 151 -1.5 {NoGravity:1b,Invulnerable:1b,DisabledSlots:4144959,"
                                + "equipment:{head:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:custom_name\":\"Corrupted Red Relic\"}}}}")
                        .spawn(0.5, 0.5, 0f)
                        .build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    boolean relic = ctx.computeOnClient(mc -> {
                        for (var e : mc.level.entitiesForRendering()) {
                            if (e instanceof ArmorStand a && a.distanceToSqr(mc.player) < 20.25
                                    && a.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getDisplayName().getString().contains("Relic")) {
                                return true;
                            }
                        }
                        return false;
                    });
                    check(s, relic, "premise: no relic armor stand within 4.5 blocks on the client");

                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.relicAura = true;
                        FlawzerConfig.INSTANCE.relics = true;
                    });
                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.waitTicks(20);
                    int before = PacketTrace.sent("interact");
                    check(s, before == 0, "control: the aura clicked " + before + " times before Maxor's line");

                    server.command(MAXOR);
                    ctx.waitTicks(40);
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.relicAura = false);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    int clicks = PacketTrace.sent("interact");
                    s.log("relic aura in the boss for 40 ticks: " + clicks + " interact, max "
                            + PacketTrace.maxPerTick("interact") + " in one tick");
                    // A half turn takes at most 0.9 s (18 ticks); then one click every 4 ticks.
                    check(s, clicks >= 3, "the aura sent only " + clicks + " interact in 40 ticks");
                    s.assertDetectorWorks();
                });
    }

    // ----------------------------------------------------------------------------------------------- cauldron

    /** The red cauldron at its F7 spot (51, 7, 42). Placements are refused there, as a server would. */
    private static TestMap cauldronMap(TestServer server, float pitch) {
        return TestMap.on(server)
                .platform(51, 6, 45, 6)
                .walls(3)
                .command("forceload add 44 38 58 52")
                .command("setblock 51 7 42 minecraft:cauldron")
                .protect(45, 7, 39, 57, 10, 51)
                .survival()
                .clearInventory()
                .command(GIVE_RED_RELIC)
                .spawn(51.5, 45.5, 180f, pitch);
    }

    /** Holding the red relic within 6 blocks of its cauldron, looking up and away: the aura turns to it, then uses it. */
    private void cauldronAura(ClientGameTestContext ctx) {
        Scenario.run(ctx, "94-flawzer-grim-cauldron-aura",
                (server, s) -> cauldronMap(server, -20f).build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    String held = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getHoverName().getString());
                    check(s, held.equals("Corrupted Red Relic"), "premise: holding '" + held + "'");
                    String looking = ctx.computeOnClient(mc -> String.valueOf(mc.hitResult.getType()));
                    s.log("holding the red relic, crosshair on " + looking + " (not the cauldron)");

                    server.command(MAXOR);
                    ctx.waitTicks(10);
                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.cauldronAura = true;
                        FlawzerConfig.INSTANCE.relics = true;
                    });
                    // The server refuses the placement but never resends the hand slot, so after each click the
                    // client thinks the relic is gone and the aura (rightly) stops. Hand it back every 8 ticks so the
                    // run measures repeated aimed clicks, not just the first. The server still thinks the relic is in
                    // hand, so giving the same item sends nothing: empty the slot for a tick first, then give it back.
                    for (int t = 4; t <= 40; t += 4) {
                        ctx.waitTicks(4);
                        if (t % 8 == 0) {
                            server.command("item replace entity @p weapon.mainhand with minecraft:air");
                            ctx.waitTick();
                            server.command(GIVE_RED_RELIC);
                        }
                        int tick = t;
                        s.log(ctx.computeOnClient(mc -> String.format(Locale.ROOT,
                                "t%2d hand='%s' x%d crosshair=%s rotating=%s front=%s yaw=%.1f pitch=%.1f",
                                tick, mc.player.getMainHandItem().getHoverName().getString(),
                                mc.player.getMainHandItem().getCount(),
                                mc.hitResult instanceof BlockHitResult b ? b.getBlockPos().toShortString() : String.valueOf(mc.hitResult.getType()),
                                dev.flawzer.addons.util.RotationUtils.isRotating(),
                                mc.level.getBlockState(new BlockPos(51, 7, 43)).getBlock().getName().getString(),
                                mc.player.getYRot(), mc.player.getXRot())));
                    }
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.cauldronAura = false);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    int on = PacketTrace.sent("use_item_on");
                    int use = PacketTrace.sent("use_item");
                    s.log("cauldron aura 40 ticks: " + on + " use_item_on, " + use + " use_item, " + PacketTrace.sent("swing") + " swing");
                    check(s, on >= 4, "the aura sent only " + on + " use_item_on in 40 ticks with the relic handed back 5 times");
                    s.assertDetectorWorks();
                });
    }

    /** Spawned looking at the red cauldron: nothing until the pick-up message, then exactly one right-click. */
    private void cauldronTriggerbot(ClientGameTestContext ctx) {
        Scenario.run(ctx, "95-flawzer-grim-cauldron-trigger",
                (server, s) -> cauldronMap(server, 20.5f).build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                            ? b.getBlockPos().toShortString() : String.valueOf(mc.hitResult.getType()));
                    check(s, target.equals("51, 7, 42"), "premise: the crosshair is on " + target + ", not the cauldron");

                    server.command(MAXOR);
                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.cauldronTriggerbot = true;
                        FlawzerConfig.INSTANCE.relics = true;
                    });
                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.waitTicks(20);
                    int early = PacketTrace.sent("use_item_on");
                    check(s, early == 0, "control: " + early + " use_item_on before the pick-up message");

                    String name = ctx.computeOnClient(mc -> mc.player.getName().getString());
                    server.command("tellraw @a \"" + name + " picked the Corrupted Red Relic!\"");
                    ctx.waitTicks(30);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    int clicks = PacketTrace.sent("use_item_on");
                    s.log("after the pick-up message, 30 ticks: " + clicks + " use_item_on");
                    check(s, clicks == 1, "expected exactly 1 use_item_on, got " + clicks);
                    s.assertDetectorWorks();
                });
    }

    // ------------------------------------------------------------------------------------------ relic look

    /**
     * The red relic at its F7 spot; the player right-clicks it by hand. Relic Look then turns toward the red
     * cauldron (51, 7.7, 42.8), steering the movement keys, and holds forward once it gets there.
     */
    private void relicLook(ClientGameTestContext ctx) {
        Scenario.run(ctx, "96-flawzer-grim-relic-look",
                (server, s) -> TestMap.on(server)
                        .platform(36, 6, 51, 20)
                        .walls(3)
                        .survival()
                        .clearInventory()
                        .command("summon minecraft:armor_stand 21.5 7 60.5 {NoGravity:1b,Invulnerable:1b,"
                                + "equipment:{head:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:custom_name\":\"Corrupted Red Relic\"}}}}")
                        .spawn(21.5, 62.5, 180f, 20f)
                        .build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> {
                        allOff();
                        FlawzerConfig.INSTANCE.relicRotationSpeedMin = 165;
                        FlawzerConfig.INSTANCE.relicRotationSpeedMax = 245;
                        FlawzerConfig.INSTANCE.relicLook = true;
                        FlawzerConfig.INSTANCE.relics = true;
                    });
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult e
                            ? e.getEntity().getType().toShortString() : String.valueOf(mc.hitResult.getType()));
                    check(s, target.equals("armor_stand"), "premise: the crosshair is on " + target + ", not the relic");
                    double[] start = s.playerPosition();
                    double startDist = Math.hypot(51 - start[0], 42.8 - start[2]);

                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.getInput().pressKey(o -> o.keyUse);
                    float lastYaw = ctx.computeOnClient(mc -> mc.player.getYRot());
                    float biggestStep = 0;
                    for (int t = 0; t < 30; t++) {
                        ctx.waitTick();
                        float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
                        biggestStep = Math.max(biggestStep, Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - lastYaw)));
                        lastYaw = yaw;
                    }
                    boolean forward = ctx.computeOnClient(mc -> mc.options.keyUp.isDown());
                    ctx.waitTicks(30);
                    ctx.runOnClient(mc -> mc.options.keyUp.setDown(false));
                    ctx.runOnClient(mc -> PacketTrace.stop());

                    double[] end = s.playerPosition();
                    double endDist = Math.hypot(51 - end[0], 42.8 - end[2]);
                    float wantYaw = (float) Math.toDegrees(Math.atan2(-(51 - end[0]), 42.8 - end[2]));
                    float yawError = Math.abs(net.minecraft.util.Mth.wrapDegrees(lastYaw - wantYaw));
                    s.log(String.format(Locale.ROOT, "interact sent: %d; yaw %.1f vs %.1f toward the cauldron (off by %.1f), "
                                    + "biggest turn in one tick %.1f, forward held after the turn: %s, distance %.1f -> %.1f",
                            PacketTrace.sent("interact"), lastYaw, wantYaw, yawError, biggestStep, forward, startDist, endDist));
                    check(s, PacketTrace.sent("interact") >= 1, "the right-click on the relic sent no interact");
                    check(s, yawError < 10, "did not end up facing the cauldron (off by " + yawError + ")");
                    check(s, forward, "forward was not held after the turn");
                    check(s, startDist - endDist > 4, "walked only " + (startDist - endDist) + " blocks toward the cauldron");
                    s.assertDetectorWorks();
                });
    }

    // -------------------------------------------------------------------------------------------- helpers

    private static void allOff() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.leverTriggerbot = c.leverForGate = c.leverForDevice = false;
        c.relics = c.relicAura = c.cauldronAura = c.cauldronTriggerbot = c.relicLook = c.relicRenderSpawnBox = false;
        c.relicYawOffsetMin = c.relicYawOffsetMax = c.relicPitchOffsetMin = c.relicPitchOffsetMax = 0;
        c.terminals = c.terminalTriggerbot = c.terminalShowHitbox = false;
        FlawzerConfig.save();
    }

    private static void check(Scenario s, boolean ok, String failure) {
        if (!ok) {
            throw new AssertionError("[" + s.name() + "] " + failure);
        }
    }
}
