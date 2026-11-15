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
 * The dungeon features ported from kittycat 1.0.0 (26.1.2), against GrimAC.
 *
 * <p>Every scenario first proves the feature did what it is for (the packet it sends, counted on the wire, and
 * where the server can say so, the server's own state), with a control where the feature is off, then runs the
 * positive control. A clean result here is a statement about GrimAC only: Hypixel's Watchdog leaves no verbose
 * and can still act on reaction time, regularity or anything else Grim allows.
 *
 * <p>Run them all:  {@code ./gradlew runClientGameTest -Pscenario=flawzer-grim}
 */
public class FlawzerGrimTests implements FabricClientGameTest {
    private static final String GIVE_RED_RELIC =
        "item replace entity @p weapon.mainhand with minecraft:player_head[custom_name=\"Corrupted Red Relic\"]";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        each(() -> leverTriggerbot(ctx));
        each(() -> terminalTriggerbot(ctx));
        each(() -> cauldronTriggerbot(ctx));
        each(() -> dungeonBreaker(ctx));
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

    /**
     * A terminal two blocks ahead, built like Hypixel's: an "Inactive Terminal" stand with a "CLICK HERE" stand at its
     * feet. The triggerbot right-clicks it once and only once while you keep looking at it.
     */
    private void terminalTriggerbot(ClientGameTestContext ctx) {
        Scenario.run(ctx, "92-flawzer-grim-terminal",
                (server, s) -> TestMap.on(server)
                        .platform(8)
                        .walls(3)
                        .survival()
                        .clearInventory()
                        .command("summon minecraft:armor_stand 0.5 151.35 2.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b,Invulnerable:1b}")
                        .command("summon minecraft:armor_stand 0.5 151 2.5 {CustomName:\"CLICK HERE\",CustomNameVisible:1b,NoGravity:1b,Invulnerable:1b}")
                        .spawn(0.5, 0.5, 0f)
                        .build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult e
                            ? e.getEntity().getName().getString() : String.valueOf(mc.hitResult.getType()));
                    check(s, target.equals("Inactive Terminal") || target.equals("CLICK HERE"),
                            "premise: the crosshair is on " + target);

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

    /** Spawned looking at the red cauldron: nothing until the pick-up message, then exactly one right-click. */
    private void cauldronTriggerbot(ClientGameTestContext ctx) {
        Scenario.run(ctx, "95-flawzer-grim-cauldron-trigger",
                (server, s) -> cauldronMap(server, 20.5f).build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> allOff());
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                            ? b.getBlockPos().toShortString() : String.valueOf(mc.hitResult.getType()));
                    check(s, target.equals("51, 7, 42"), "premise: the crosshair is on " + target + ", not the cauldron");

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

    // ------------------------------------------------------------------------------------- dungeon breaker

    /**
     * Three highlighted stone bricks in a row straight ahead, the player spawned looking at the first, holding a
     * diamond pickaxe tagged DUNGEONBREAKER, in survival. The triggerbot holds left click and mines the first; the next
     * one along the crosshair is then under it and also highlighted, so it mines that, then the third. The fourth brick
     * is not highlighted and stays. Mining is vanilla mining with a held button, judged by the anticheat as such.
     */
    private void dungeonBreaker(ClientGameTestContext ctx) {
        Scenario.run(ctx, "96-flawzer-grim-dungeonbreaker",
                (server, s) -> TestMap.on(server)
                        .platform(8)
                        .walls(3)
                        .fill(0, 152, 2, 0, 152, 5, "stone_bricks")
                        .survival()
                        .clearInventory()
                        .command("item replace entity @p weapon.mainhand with minecraft:diamond_pickaxe"
                                + "[custom_name=\"Dungeonbreaker\",custom_data={id:\"DUNGEONBREAKER\"}]")
                        .spawn(0.5, 0.5, 0f, 0f)
                        .build(),
                (server, s) -> {
                    ctx.runOnClient(mc -> {
                        allOff();
                        FlawzerConfig c = FlawzerConfig.INSTANCE;
                        c.dungeonBreakerBlocks.clear();
                        for (int z = 2; z <= 4; z++) {
                            dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block b =
                                    new dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block();
                            b.x = 0;
                            b.y = 152;
                            b.z = z;
                            b.color = 0xFF5555;
                            c.dungeonBreakerBlocks.add(b);
                        }
                        c.dungeonBreakerHighlight = true;
                        c.dungeonBreakerTriggerbot = true;
                    });
                    String target = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                            ? b.getBlockPos().toShortString() : String.valueOf(mc.hitResult.getType()));
                    String held = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getHoverName().getString());
                    check(s, target.equals("0, 152, 2") && held.equals("Dungeonbreaker"),
                            "premise: crosshair on the first brick and holding the Dungeonbreaker; got " + target + ", " + held);

                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.waitTicks(20);
                    int off = PacketTrace.sent("player_action");
                    check(s, off == 0, "control: " + off + " player_action with the feature off");

                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreaker = true);
                    int t = 0;
                    while (t < 100 && !ctx.computeOnClient(mc -> mc.level.getBlockState(new BlockPos(0, 152, 4)).isAir())) {
                        ctx.waitTick();
                        t++;
                    }
                    ctx.waitTicks(10);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    String row = ctx.computeOnClient(mc -> {
                        StringBuilder r = new StringBuilder();
                        for (int z = 2; z <= 5; z++) {
                            r.append(mc.level.getBlockState(new BlockPos(0, 152, z)).isAir() ? "air " : "brick ");
                        }
                        return r.toString().trim();
                    });
                    boolean stillHeld = ctx.computeOnClient(mc -> mc.options.keyAttack.isDown());
                    s.log("dungeon breaker: " + t + " ticks to mine the three highlighted bricks; row now [" + row + "]; "
                            + PacketTrace.sent("player_action") + " player_action, " + PacketTrace.sent("swing")
                            + " swing; left click held afterwards: " + stillHeld);
                    check(s, row.equals("air air air brick"), "expected the three highlighted bricks mined and the fourth left, got " + row);
                    check(s, !stillHeld, "left click still held after the highlighted bricks were gone");
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreaker = false);
                    s.assertDetectorWorks();
                });
    }

    // -------------------------------------------------------------------------------------------- helpers

    private static void allOff() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.leverTriggerbot = c.leverForGate = c.leverForDevice = false;
        c.relics = c.cauldronTriggerbot = c.relicRenderSpawnBox = false;
        c.terminals = c.terminalTriggerbot = c.terminalShowHitbox = false;
        c.dungeonBreaker = false;
        FlawzerConfig.save();
    }

    private static void check(Scenario s, boolean ok, String failure) {
        if (!ok) {
            throw new AssertionError("[" + s.name() + "] " + failure);
        }
    }
}
