package dev.testkit.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.feature.RouteRecorder;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.KeyMapping;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * FSM against GrimAC.
 *
 * <p>Every scenario first proves the feature actually did something (packets sent, jumps made), then runs
 * the positive control, so a clean result means "Grim watched this and said nothing", not "nothing happened".
 *
 * <p>Run them all:  {@code ./gradlew runClientGameTest -Pscenario=flawzer}
 */
public class FlawzerTests implements FabricClientGameTest {

    /** Hotbar slot the fake Bonzo's Staff is put in; the player starts on slot 0. */
    private static final int STAFF_SLOT = 3;
    private static final String GIVE_STAFF = "item replace entity @p hotbar." + STAFF_SLOT
            + " with minecraft:blaze_rod[custom_name=\"Bonzo's Staff\"]";
    /** AutoBonzo's turn time each way, pinned so a saved config cannot change what is tested. */
    private static final int TURN_TICKS = 8;
    /** Extra early ticks for bonzo rings, and the hotkey aim, pinned like TURN_TICKS. */
    private static final int EARLY_TICKS = 2;
    private static final float BONZO_PITCH = 75f;
    private static final String GIVE_FILLER = "item replace entity @p hotbar.0 with minecraft:stone";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        // Watchable runs: no view bobbing, and the F5 third-person camera so the player's movement is visible.
        // Both are client display settings only; neither changes a packet the anticheat sees.
        ctx.runOnClient(mc -> {
            mc.options.bobView().set(false);
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
        });
        each(() -> autoBonzoStanding(ctx));
        each(() -> autoBonzoSprinting(ctx));
        each(() -> autoBonzoSwapModes(ctx));
        each(() -> jumpRings(ctx, "62-flawzer-jumpring-walk", false));
        each(() -> jumpRings(ctx, "63-flawzer-jumpring-sprint", true));
        each(() -> bonzoRings(ctx, "64-flawzer-bonzoring", TURN_TICKS));
        // Turn time 0: the shot is due the tick the ring is reached, the case most likely to swap and use at once.
        each(() -> bonzoRings(ctx, "66-flawzer-bonzoring-instant", 0));
        // Vanilla sprint, the edge inside the ring; then 600 speed with the edge outside it (armed by walking in);
        // then Edge distance 0.2, which must still jump that far over the edge.
        each(() -> edgeRings(ctx, "67-flawzer-edgering", 0, 0.0, 1.0, 2.0, 2, new int[]{-30, -10, 10}, true));
        each(() -> edgeRings(ctx, "68-flawzer-edgering-speed600", 600, 0.0, 4.0, 1.5, 3, new int[]{-30, 10, 50}, false));
        each(() -> edgeRings(ctx, "69-flawzer-edgering-distance", 0, 0.2, 1.0, 2.0, 2, new int[]{-30, -10, 10}, true));
        // One big ring over two gaps: after the first jump you land back inside it, and it jumps you at the next edge.
        each(() -> edgeRings(ctx, "50-flawzer-edgering-twice", 0, 0.0, -6.0, 9.0, 2, new int[]{-30, -22}, true, true));
        each(() -> edgeRings(ctx, "51-flawzer-edgering-twice-speed600", 600, 0.0, -10.0, 14.0, 3, new int[]{-30, -15}, false, true));
        // Eight gaps at uneven spacing, so the takeoff falls at every point of a 600-speed step: never a tick early.
        each(() -> edgeRings(ctx, "52-flawzer-edgering-speed600-phases", 600, 0.0, 4.0, 1.5, 3,
                new int[]{-30, -2, 27, 55, 86, 113, 145, 171}, false));
        // The same with the defaults as shipped (Jump at the last tick on since 0.56, Edge distance 0): never a tick early.
        each(() -> edgeRings(ctx, "53-flawzer-edgering-speed600-default", 600, 0.0, 4.0, 1.5, 3,
                new int[]{-30, -2, 27, 55, 86, 113, 145, 171}, false, false, true, 5, 8));
        // Tiny rings (radius 0.3) at 600 speed: a 1.1-block step carries you over them between two ticks, so they must
        // arm from the step itself; every gap still jumped from its last tick on the block.
        each(() -> edgeRings(ctx, "55-flawzer-edgering-speed600-tiny-rings", 600, 0.0, 4.0, 0.3, 3,
                new int[]{-30, -2, 27, 55, 86, 113, 145, 171}, false, false, true, 5, 8));
        // Re-jump delay 40: the second gap comes about 26 ticks after the first jump, so the ring must not jump it.
        each(() -> edgeRings(ctx, "54-flawzer-edgering-rejump-delay", 0, 0.0, -6.0, 9.0, 2, new int[]{-30, -22}, true, true,
                true, 40, 1));
        each(() -> jumpRingRejump(ctx));
        each(() -> jumpRingShape(ctx, false));
        each(() -> jumpRingShape(ctx, true));
        each(() -> edgeRingShape(ctx, false));
        each(() -> routeRecord(ctx));
        each(() -> edgeRingShape(ctx, true));
        for (int speed = 100; speed <= 700; speed += 100) {
            int s = speed;
            each(() -> jumpRingsAtSpeed(ctx, s));
        }
        // Bonzo at high speed only: 500, 600 and 700.
        for (int speed : new int[]{500, 600, 700}) {
            each(() -> autoBonzoBounce(ctx, speed));
        }
        for (int speed : new int[]{500, 600, 700}) {
            each(() -> gapRun(ctx, speed, BONZO_PITCH));
        }
        // Like the F7 clip: sprinting fast, shooting the ground a couple of blocks AHEAD (pitch ~40), and
        // overtaking the slow balloon so the blast lands behind the player and throws them forward.
        for (int speed : new int[]{500, 600, 700}) {
            each(() -> gapRun(ctx, speed, 40f));
        }
    }

    /**
     * Run one scenario and, if it fails, record it and carry on, so one failure does not hide the results of
     * every scenario after it in this class. {@link Scenario#run} has already disconnected by the time it throws.
     */
    private static void each(Runnable scenario) {
        try {
            scenario.run();
        } catch (AssertionError | RuntimeException failure) {
            dev.testkit.harness.SuiteVerdict.fail(FlawzerTests.class.getSimpleName(), failure);
        }
    }

    // ------------------------------------------------------------------------------------------ AutoBonzo

    /** Press the AutoBonzo key ten times standing still: slot swap, pitch snap to 90, use, restore. */
    private void autoBonzoStanding(ClientGameTestContext ctx) {
        Scenario.run(ctx, "60-flawzer-autobonzo-stand",
                (server, s) -> TestMap.on(server)
                        .platform(8)
                        .catchFloor(140)
                        .survival()
                        .clearInventory()
                        .command(GIVE_FILLER)
                        .command(GIVE_STAFF)
                        .spawn(0.5, 0.5, 0f)
                        .build(),
                (server, s) -> {
                    KeyMapping key = setUpAutoBonzo(ctx, s);
                    ctx.runOnClient(mc -> PacketTrace.start());
                    int presses = 10;
                    for (int i = 0; i < presses; i++) {
                        pressAndCheckRestore(ctx, s, key, i);
                        ctx.waitTicks(30);
                    }
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    assertBonzoPackets(s, presses);
                    s.assertDetectorWorks();
                });
    }

    /** The same presses while sprint-jumping, where a pitch snap and a slot swap mid-air are more visible. */
    private void autoBonzoSprinting(ClientGameTestContext ctx) {
        Scenario.run(ctx, "61-flawzer-autobonzo-sprint",
                (server, s) -> TestMap.on(server)
                        .platform(48)
                        .walls(4)
                        .catchFloor(140)
                        .survival()
                        .clearInventory()
                        .command(GIVE_FILLER)
                        .command(GIVE_STAFF)
                        .spawn(-40.5, 0.5, -90f)
                        .build(),
                (server, s) -> {
                    KeyMapping key = setUpAutoBonzo(ctx, s);
                    double[] start = s.playerPosition();
                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.getInput().holdKey(o -> o.keyJump);
                    int presses = 8;
                    for (int i = 0; i < presses; i++) {
                        ctx.waitTicks(17);   // odd spacing so presses land at different points of the jump arc
                        pressAndCheckRestore(ctx, s, key, i);
                    }
                    ctx.getInput().releaseKey(o -> o.keyJump);
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.runOnClient(mc -> PacketTrace.stop());

                    double[] end = s.playerPosition();
                    double travelled = Math.hypot(end[0] - start[0], end[2] - start[2]);
                    s.log(String.format(Locale.ROOT, "travelled %.1f blocks while pressing", travelled));
                    if (travelled < 15) {
                        throw new AssertionError("only travelled " + travelled + " blocks — the player did not run");
                    }
                    assertBonzoPackets(s, presses);
                    s.assertDetectorWorks();
                });
    }

    /**
     * The swap switches, one key press each, standing still: Swap back with Swap back delay 6, the swap there and back
     * with the swap back 6 server ticks after the use; Auto swap off with stone in hand, nothing at all; Auto swap
     * on with Swap back off, one use and one slot change (to the staff), the hand left on it; Auto swap off with the staff
     * now in hand, one use and no slot change. No 0-tick swap in any case.
     */
    private void autoBonzoSwapModes(ClientGameTestContext ctx) {
        Scenario.run(ctx, "65-flawzer-autobonzo-swapmodes",
                (server, s) -> TestMap.on(server)
                        .platform(8)
                        .catchFloor(140)
                        .survival()
                        .clearInventory()
                        .command(GIVE_FILLER)
                        .command(GIVE_STAFF)
                        .spawn(0.5, 0.5, 0f)
                        .build(),
                (server, s) -> {
                    KeyMapping key = setUpAutoBonzo(ctx, s);
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.bonzoSwapBackDelay = 6);
                    int[] delayed = bonzoPress(ctx, s, key);
                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.bonzoSwapBackDelay = 1;
                        FlawzerConfig.INSTANCE.bonzoAutoSwap = false;
                        FlawzerConfig.INSTANCE.bonzoSwapBack = true;
                    });
                    int[] noSwap = bonzoPress(ctx, s, key);
                    ctx.runOnClient(mc -> {
                        FlawzerConfig.INSTANCE.bonzoAutoSwap = true;
                        FlawzerConfig.INSTANCE.bonzoSwapBack = false;
                    });
                    int[] stay = bonzoPress(ctx, s, key);
                    ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.bonzoAutoSwap = false);
                    int[] held = bonzoPress(ctx, s, key);
                    s.log("auto bonzo swap modes (uses / slot changes / hand on slot / 0-tick ticks / use to next swap): swap back"
                            + " delay 6 " + Arrays.toString(delayed) + "; auto swap off, stone in hand "
                            + Arrays.toString(noSwap) + "; swap back off " + Arrays.toString(stay) + "; auto swap off, staff in hand "
                            + Arrays.toString(held));
                    if (delayed[0] != 1 || delayed[1] != 2 || delayed[2] != 1 || delayed[3] != 0 || delayed[4] != 6) {
                        throw new AssertionError("Swap back delay 6: expected 1 use, 2 slot changes, hand back on slot 1,"
                                + " no 0-tick swap, swap back 6 ticks after the use; got " + Arrays.toString(delayed));
                    }
                    if (noSwap[0] != 0 || noSwap[1] != 0 || noSwap[2] != 1) {
                        throw new AssertionError("Auto swap off with stone in hand still did something: " + Arrays.toString(noSwap));
                    }
                    if (stay[0] != 1 || stay[1] != 1 || stay[2] != STAFF_SLOT + 1 || stay[3] != 0) {
                        throw new AssertionError("Swap back off: expected 1 use, 1 slot change, hand on the staff, no 0-tick swap; got "
                                + Arrays.toString(stay));
                    }
                    if (held[0] != 1 || held[1] != 0 || held[2] != STAFF_SLOT + 1) {
                        throw new AssertionError("Auto swap off, staff in hand: expected 1 use and no slot change; got "
                                + Arrays.toString(held));
                    }
                    s.assertDetectorWorks();
                });
    }

    /**
     * One key press and the whole turn: {uses, slot changes, hand slot (1-based), server ticks with swap and use, server
     * ticks from a use to the next slot change}.
     */
    private static int[] bonzoPress(ClientGameTestContext ctx, Scenario s, KeyMapping key) {
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> PacketTrace.start());
        ctx.getInput().pressKey(key);
        ctx.waitTicks(2 * TURN_TICKS + 10);
        ctx.runOnClient(mc -> PacketTrace.stop());
        SwapCheck.Result r = SwapCheck.run();
        r.offending().forEach(line -> s.log("  0-tick swap in one server tick: " + line));
        int hand = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()) + 1;
        return new int[]{PacketTrace.sent("use_item"), PacketTrace.sent("set_carried_item"), hand, r.sameTick(),
                r.nearestAfter()};
    }

    /** Pin the config, rebind the key to B, and prove the staff is where the mod will look for it. */
    private static KeyMapping setUpAutoBonzo(ClientGameTestContext ctx, Scenario s) {
        ctx.runOnClient(mc -> {
            resetConfig();
            FlawzerConfig.INSTANCE.autoBonzo = true;
            FlawzerConfig.INSTANCE.bonzoPitch = BONZO_PITCH;
            FlawzerConfig.INSTANCE.bonzoTurnTicks = TURN_TICKS;
            FlawzerConfig.INSTANCE.bonzoJump = true;
            FlawzerConfig.INSTANCE.bonzoAutoSwap = true;
            FlawzerConfig.INSTANCE.bonzoSwapBack = true;
            FlawzerConfig.INSTANCE.bonzoSwapBackDelay = 1;
            mc.player.getInventory().setSelectedSlot(0);
            mc.player.setXRot(0f);
        });
        // The mod's default binding is key code 5, which is not a keyboard key, so bind it to B for the test.
        KeyMapping key = ctx.computeOnClient(mc -> {
            KeyMapping k = Arrays.stream(mc.options.keyMappings)
                    .filter(m -> m.getName().equals("key.flawzer.auto_bonzo"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("AutoBonzo key mapping not registered — is the mod loaded?"));
            k.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_B));
            KeyMapping.resetMapping();
            return k;
        });
        String staff = ctx.computeOnClient(mc ->
                mc.player.getInventory().getItem(STAFF_SLOT).getHoverName().getString());
        if (!staff.contains("Bonzo's Staff")) {
            throw new AssertionError("hotbar slot " + STAFF_SLOT + " holds \"" + staff + "\", not the staff");
        }
        s.log("staff in hotbar slot " + STAFF_SLOT + ", key bound to B");
        ctx.waitTicks(5);
        return key;
    }

    /** One press: the mod must swap to the staff, then put the slot and pitch back within a few ticks. */
    private static void pressAndCheckRestore(ClientGameTestContext ctx, Scenario s, KeyMapping key, int i) {
        float yawBefore = ctx.computeOnClient(mc -> mc.player.getYRot());
        float pitchBefore = ctx.computeOnClient(mc -> mc.player.getXRot());
        ctx.getInput().pressKey(key);
        // Turn there, fire, turn back: 2 x TURN_TICKS, plus slack. Sample the pitch every tick to measure the turn.
        float last = pitchBefore;
        float maxStep = 0;
        float lowest = pitchBefore;
        for (int t = 0; t < 2 * TURN_TICKS + 4; t++) {
            ctx.waitTick();
            float now = ctx.computeOnClient(mc -> mc.player.getXRot());
            maxStep = Math.max(maxStep, Math.abs(now - last));
            lowest = Math.max(lowest, now);
            last = now;
        }
        int slot = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
        float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
        float pitch = ctx.computeOnClient(mc -> mc.player.getXRot());
        s.log(String.format(Locale.ROOT, " press %d: slot back to %d, aimed down to %.1f, back to yaw %.1f pitch %.1f, "
                + "biggest turn in one tick %.1f deg", i + 1, slot, lowest, yaw, pitch, maxStep));
        if (slot != 0 || Math.abs(pitch - pitchBefore) > 0.01f || Math.abs(yaw - yawBefore) > 0.01f) {
            throw new AssertionError("press " + (i + 1) + " did not restore slot/aim (slot " + slot + ", yaw " + yaw
                    + ", pitch " + pitch + ") — AutoBonzo did not complete its cycle");
        }
        if (lowest < BONZO_PITCH - 1f) {
            throw new AssertionError("press " + (i + 1) + " only aimed down to " + lowest + " — never reached the aim");
        }
        // The turn spread over TURN_TICKS with smoothstep peaks at 1.5x the average step.
        if (maxStep > Math.abs(BONZO_PITCH - pitchBefore) / TURN_TICKS * 1.5f + 0.5f) {
            throw new AssertionError("press " + (i + 1) + " turned " + maxStep + " degrees in one tick — not a smooth turn");
        }
    }

    /** Each press must have produced a use and two slot changes on the wire. */
    private static void assertBonzoPackets(Scenario s, int presses) {
        int uses = PacketTrace.sent("use_item");
        int swaps = PacketTrace.sent("set_carried_item");
        int rotations = PacketTrace.sent("move_player_rot") + PacketTrace.sent("move_player_pos_rot");
        s.log("wire: " + uses + " use_item, " + swaps + " set_carried_item, " + rotations + " rotation packets, "
                + "max use_item in one tick " + PacketTrace.maxPerTick("use_item"));
        if (uses < presses) {
            throw new AssertionError(presses + " presses but only " + uses + " use_item packets — the staff was not used");
        }
        if (swaps < presses * 2) {
            throw new AssertionError(presses + " presses but only " + swaps + " slot changes — the swap did not happen");
        }
        assertNoSameTickSwap(s);
    }

    /** No 0-tick swaps on the wire (see {@link SwapCheck}); the trace must hold at least one use. */
    static void assertNoSameTickSwap(Scenario s) {
        SwapCheck.Result r = SwapCheck.run();
        r.offending().forEach(line -> s.log("  0-tick swap in one server tick: " + line));
        s.log("swap check: " + r.summary());
        if (r.uses() == 0) {
            throw new AssertionError("premise: no use in the trace, so nothing was checked");
        }
        if (r.sameTick() > 0) {
            throw new AssertionError(r.sameTick() + " server tick(s) changed the held slot and used an item (0-tick swap)");
        }
    }

    // ----------------------------------------------------------------------------------------- Jump rings

    /** Walk (or sprint) in a straight line through six jump rings; each one must make the player jump. */
    private void jumpRings(ClientGameTestContext ctx, String name, boolean sprint) {
        Scenario.run(ctx, name,
                (server, s) -> TestMap.on(server)
                        .platform(48)
                        .walls(4)
                        .catchFloor(140)
                        .survival()
                        .clearInventory()
                        .spawn(-40.5, 0.5, -90f)
                        .build(),
                (server, s) -> {
                    double[] start = s.playerPosition();
                    double groundY = start[1];
                    double[] ringX = {-34, -24, -14, -4, 6, 16};
                    // Small enough that the jump lands past the ring, so each ring jumps once (no re-jump).
                    double radius = 1.0;
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        for (double x : ringX) {
                            FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(x, groundY, 0.5, radius));
                        }
                        FlawzerConfig.INSTANCE.jumpRings = true;
                    });

                    ctx.getInput().holdKey(o -> o.keyUp);
                    if (sprint) {
                        ctx.getInput().holdKey(o -> o.keySprint);
                    }
                    int jumps = 0;
                    List<double[]> ringJumps = new ArrayList<>();
                    boolean wasOnGround = true;
                    double peak = groundY;
                    for (int tick = 0; tick < 600; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{
                                mc.player.getX(), mc.player.getY(), mc.player.onGround() ? 1 : 0,
                                mc.player.getDeltaMovement().x, FlawzerConfig.INSTANCE.rings.size(),
                                FlawzerConfig.INSTANCE.jumpRings ? 1 : 0, mc.gui.screen() != null ? 1 : 0});
                        boolean onGround = at[2] > 0;
                        // The mod's own edge test, evaluated here too, so a missing jump says whether the
                        // condition never held or held and the jump did not take.
                        double[] edge = ctx.computeOnClient(mc -> {
                            var p = mc.player;
                            var v = p.getDeltaMovement();
                            for (double x : ringX) {
                                double now = Math.hypot(p.getX() - x, p.getZ() - 0.5);
                                double next = Math.hypot(2 * p.getX() - p.xo - x, 2 * p.getZ() - p.zo - 0.5);
                                if (now < radius && next >= radius) {
                                    return new double[]{1, now, next, v.y};
                                }
                            }
                            return new double[]{0, 0, 0, v.y};
                        });
                        if (edge[0] > 0) {
                            s.log(String.format(Locale.ROOT, " t%3d x=%7.2f y=%7.3f ground=%s edge=%s now=%.3f next=%.3f vy=%.3f",
                                    tick, at[0], at[1], onGround ? "Y" : "n", edge[0] > 0 ? "Y" : "n",
                                    edge[1], edge[2], edge[3]));
                        }
                        if (tick % 20 == 0) {
                            s.log(String.format(Locale.ROOT,
                                    " t%3d x=%7.2f y=%6.2f ground=%s vx=%.3f rings=%d enabled=%s screen=%s",
                                    tick, at[0], at[1], onGround ? "Y" : "n", at[3], (int) at[4],
                                    at[5] > 0 ? "Y" : "n", at[6] > 0 ? "Y" : "n"));
                        }
                        if (wasOnGround && !onGround && at[1] > groundY) {
                            jumps++;
                            s.log(String.format(Locale.ROOT, " jump %d at x=%.2f (tick %d)", jumps, at[0], tick));
                            ringJumps.add(new double[]{at[0], tick});
                        }
                        peak = Math.max(peak, at[1]);
                        wasOnGround = onGround;
                        if (at[0] > 30) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(20);

                    double endX = s.playerPosition()[0];
                    long passed = Arrays.stream(ringX).filter(x -> x + radius < endX).count();
                    s.log(String.format(Locale.ROOT, "%s: ended at x=%.1f, crossed %d ring edges, %d jumps, peak +%.2f",
                            sprint ? "sprint" : "walk", endX, passed, jumps, peak - groundY));
                    if (passed < ringX.length) {
                        throw new AssertionError("only crossed " + passed + " of " + ringX.length + " rings — the walk did not happen");
                    }
                    checkRingJumps(s, ringJumps, ringX, radius, sprint ? 0.3 : 0.22, 5);
                    s.assertDetectorWorks();
                });
    }

    /**
     * Re-jump in a jump ring: one ring 16 blocks across, walked through with Re-jump delay 20. Each landing inside it arms
     * it again, so it jumps several times, and never sooner than 20 ticks after its last jump (a walk jump is in the air
     * about 12 ticks, so the delay is what spaces them).
     */
    /**
     * Square jump rings: a ring of radius 2 whose centre is 1.9 blocks to the side of the walking path. A circle only
     * reaches the path near its middle (about 0.6 blocks either side of it), a square along its whole side (2 blocks
     * either side). Walking through: with Square rings off the first jump is near the middle, with it on at the side.
     */
    /**
     * Square edge rings: one edge ring of radius 2 whose centre is 1.9 blocks to the side of the path and 1.5 blocks past
     * the edge of a 2-block gap. As a square it is under you from 0.5 blocks before the edge, so it is armed in time and
     * jumps the gap. As a circle the path only crosses it 0.9 blocks past the edge, after you have walked off, so you fall
     * in: the control that the shape is what decides it.
     */
    private void edgeRingShape(ClientGameTestContext ctx, boolean square) {
        int gap = -40;
        Scenario.run(ctx, square ? "47-flawzer-edgering-square" : "46-flawzer-edgering-circle",
                (server, s) -> {
                    TestMap map = runway(TestMap.on(server));
                    map.fill(gap, TestMap.GROUND_Y, -6, gap + 1, TestMap.GROUND_Y, 6, "air");
                    map.survival().clearInventory().spawn(-55.5, 0.5, -90f).build();
                },
                (server, s) -> {
                    double groundY = s.playerPosition()[1];
                    double ringX = gap + 1.5;
                    double ringZ = 0.5 - 1.9;
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        FlawzerConfig c = FlawzerConfig.INSTANCE;
                        c.jumpRings = false;
                        c.edgeRings = true;
                        c.edgeLastTick = true;
                        c.squareEdgeRings = square;
                        c.rings.add(JumpRings.Ring.edge(ringX, groundY, ringZ, 2.0));
                    });
                    double pathZ = s.playerPosition()[2];
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    double takeoffX = Double.NaN;
                    double lastGroundX = -55.5;
                    double lowest = groundY;
                    boolean wasOnGround = true;
                    for (int tick = 0; tick < 300; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{
                                mc.player.getX(), mc.player.getY(), mc.player.onGround() ? 1 : 0});
                        boolean onGround = at[2] > 0;
                        lowest = Math.min(lowest, at[1]);
                        if (wasOnGround && !onGround && at[1] > groundY && Double.isNaN(takeoffX)) {
                            takeoffX = lastGroundX;
                        }
                        if (onGround) {
                            lastGroundX = at[0];
                        }
                        wasOnGround = onGround;
                        if (at[0] > gap + 8 || at[1] < groundY - 0.9) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(10);
                    boolean fell = lowest < groundY - 0.5;
                    s.log(String.format(Locale.ROOT, "%s edge ring (centre %.1f blocks off the path and %.1f past the edge at "
                            + "x=%d, radius 2): took off at x=%.2f, lowest y %.2f (ground %.2f), %s", square ? "square"
                            : "circle", Math.abs(pathZ - ringZ), ringX - gap, gap, takeoffX, lowest, groundY,
                            fell ? "fell into the gap" : "cleared the gap"));
                    if (Math.abs(Math.abs(pathZ - ringZ) - 1.9) > 0.05) {
                        throw new AssertionError("premise: the path is not 1.9 blocks from the ring centre: " + pathZ);
                    }
                    if (square) {
                        if (Double.isNaN(takeoffX) || fell || takeoffX < gap - 1.0 || takeoffX > gap + 0.3) {
                            throw new AssertionError("square edge ring: expected a jump at the edge (x " + (gap - 1.0) + " .. "
                                    + (gap + 0.3) + ") over the gap; took off at " + takeoffX + ", fell " + fell);
                        }
                    } else if (!Double.isNaN(takeoffX) || !fell) {
                        throw new AssertionError("circle control: the path meets the circle only past the edge, so it should"
                                + " not jump and should fall in; took off at " + takeoffX + ", fell " + fell);
                    }
                    s.assertDetectorWorks();
                });
    }

    /** One run along the runway: where it took off from the ground, whether it fell, where Auto Bonzo started. */
    private record RouteRun(List<Double> takeoffs, boolean fell, double bonzoStart, double lowest) {
    }

    /**
     * Route recorder, recorded and then replayed on the same runway (a 2-block gap at x=-30):
     * <ol>
     * <li>Record into "rt" (/fs p3 record rt), sprinting: a jump pressed by hand at x=-45 on flat ground, an edge jump
     * at the gap made by an edge ring in "main", and the Auto Bonzo key pressed at x=-10 (its own jump and the bounce
     * must not become rings). /fs p3 stop. Expected in rt: 1 jump, 1 edge and 1 bonzo ring aimed at the key's pitch.</li>
     * <li>Replay with only rt on (/fs p3 use rt) and no key pressed: it must jump where the hand jump was, clear the
     * gap from its edge, and start Auto Bonzo where the key was pressed. GrimAC clean, no 0-tick swap.</li>
     * </ol>
     */
    private void routeRecord(ClientGameTestContext ctx) {
        int gap = -30;
        Scenario.run(ctx, "45-flawzer-route-record",
                (server, s) -> {
                    TestMap map = runway(TestMap.on(server));
                    map.fill(gap, TestMap.GROUND_Y, -6, gap + 1, TestMap.GROUND_Y, 6, "air");
                    map.survival().clearInventory().command(GIVE_FILLER).command(GIVE_STAFF).spawn(-55.5, 0.5, -90f).build();
                },
                (server, s) -> {
                    KeyMapping key = setUpAutoBonzo(ctx, s);
                    double groundY = s.playerPosition()[1];
                    ctx.runOnClient(mc -> {
                        FlawzerConfig c = FlawzerConfig.INSTANCE;
                        c.jumpRings = true;
                        c.edgeRings = true;
                        c.edgeLastTick = true;
                        c.bonzoRings = true;
                        c.recordRingSize = 1.0;
                        c.rings.add(JumpRings.Ring.edge(gap - 1.5, groundY, 0.5, 1.5));
                        mc.player.connection.sendCommand("fs p3 record rt");
                    });
                    ctx.waitTicks(2);
                    String recordingInto = ctx.computeOnClient(mc -> String.valueOf(RouteRecorder.set()));
                    ctx.runOnClient(mc -> PacketTrace.start());
                    RouteRun recorded = routeRun(ctx, groundY, gap, key, true);
                    ctx.runOnClient(mc -> mc.player.connection.sendCommand("fs p3 stop"));
                    ctx.waitTicks(2);
                    List<JumpRings.Ring> rt = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.stream()
                            .filter(r -> r.set.equals("rt")).toList());
                    long jumps = rt.stream().filter(r -> !r.isEdge() && !r.isBonzo()).count();
                    long edges = rt.stream().filter(JumpRings.Ring::isEdge).count();
                    List<JumpRings.Ring> bonzos = rt.stream().filter(JumpRings.Ring::isBonzo).toList();
                    StringBuilder where = new StringBuilder();
                    for (JumpRings.Ring r : rt) {
                        where.append(String.format(Locale.ROOT, " %s x=%.2f z=%.2f r=%.1f%s;", r.type, r.x, r.z, r.radius,
                                r.isBonzo() ? String.format(Locale.ROOT, " pitch %.1f", r.pitch) : ""));
                    }
                    s.log("recording into " + recordingInto + ": took off at " + recorded.takeoffs() + ", fell " + recorded.fell()
                            + ", Auto Bonzo key at x=" + String.format(Locale.ROOT, "%.2f", recorded.bonzoStart())
                            + "; rt now:" + where);
                    if (!recordingInto.equals("rt")) {
                        throw new AssertionError("/fs p3 record rt did not start recording into rt: " + recordingInto);
                    }
                    if (recorded.fell() || recorded.takeoffs().size() < 2) {
                        throw new AssertionError("premise: the recorded run should jump by hand and at the edge without falling");
                    }
                    if (jumps != 1 || edges != 1 || bonzos.size() != 1) {
                        throw new AssertionError("expected 1 jump, 1 edge and 1 bonzo ring recorded, got " + jumps + ", " + edges
                                + ", " + bonzos.size() + ":" + where);
                    }
                    if (Math.abs(bonzos.get(0).pitch - BONZO_PITCH) > 1.0) {
                        throw new AssertionError("the bonzo ring should aim at the shot's pitch " + BONZO_PITCH + ", got "
                                + bonzos.get(0).pitch);
                    }

                    // Replay: only rt on, nothing pressed.
                    ctx.runOnClient(mc -> mc.player.connection.sendCommand("fs p3 use rt"));
                    server.command("tp @a -55.5 " + (int) groundY + " 0.5 -90 0");
                    ctx.waitTicks(30);
                    RouteRun replay = routeRun(ctx, groundY, gap, key, false);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    SwapCheck.Result swaps = SwapCheck.run();
                    swaps.offending().forEach(line -> s.log("  0-tick swap in one server tick: " + line));
                    s.log("replay with only rt on: took off at " + replay.takeoffs() + ", fell " + replay.fell() + ", lowest y "
                            + String.format(Locale.ROOT, "%.2f", replay.lowest()) + ", Auto Bonzo started at x="
                            + String.format(Locale.ROOT, "%.2f", replay.bonzoStart()) + "; swap check: " + swaps.summary());
                    double handJump = recorded.takeoffs().get(0);
                    if (replay.takeoffs().isEmpty() || Math.abs(replay.takeoffs().get(0) - handJump) > 0.6) {
                        throw new AssertionError("replay: the first jump should be where the hand jump was (x=" + handJump
                                + "), got " + replay.takeoffs());
                    }
                    if (replay.fell() || replay.takeoffs().stream().noneMatch(x -> x > gap - 1.0 && x < gap + 0.3)) {
                        throw new AssertionError("replay: should jump the gap from its edge, took off at " + replay.takeoffs()
                                + ", fell " + replay.fell());
                    }
                    if (Double.isNaN(replay.bonzoStart()) || Math.abs(replay.bonzoStart() - recorded.bonzoStart()) > 1.5) {
                        throw new AssertionError("replay: Auto Bonzo should start near x=" + recorded.bonzoStart() + ", got "
                                + replay.bonzoStart());
                    }
                    if (swaps.sameTick() != 0) {
                        throw new AssertionError(swaps.sameTick() + " server tick(s) swapped and used at once (0-tick swap)");
                    }
                    s.assertDetectorWorks();
                });
    }

    /**
     * Sprint from the spawn to x=20. While recording, jump by hand at x=-45 and press the Auto Bonzo key at x=-10.
     * Takeoffs are the last ground position before each jump off the ground (Auto Bonzo's own jump left out).
     */
    private RouteRun routeRun(ClientGameTestContext ctx, double groundY, int gap, KeyMapping key, boolean pressing) {
        ctx.getInput().holdKey(o -> o.keyUp);
        ctx.getInput().holdKey(o -> o.keySprint);
        List<Double> takeoffs = new java.util.ArrayList<>();
        boolean jumped = false;
        boolean shot = false;
        boolean wasBusy = false;
        double bonzoStart = Double.NaN;
        double lastGroundX = Double.NaN;
        double lowest = groundY;
        boolean wasOnGround = true;
        for (int tick = 0; tick < 400; tick++) {
            ctx.waitTick();
            double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(),
                    mc.player.onGround() ? 1 : 0, dev.flawzer.addons.feature.AutoBonzo.busy() ? 1 : 0});
            boolean onGround = at[2] > 0;
            boolean busy = at[3] > 0;
            lowest = Math.min(lowest, at[1]);
            if (busy && !wasBusy && Double.isNaN(bonzoStart)) {
                bonzoStart = at[0];
            }
            if (wasOnGround && !onGround && at[1] > groundY && !busy && !Double.isNaN(lastGroundX)) {
                takeoffs.add(Math.round(lastGroundX * 100) / 100.0);
            }
            if (onGround) {
                lastGroundX = at[0];
            }
            wasOnGround = onGround;
            wasBusy = busy;
            if (pressing && !jumped && onGround && at[0] >= -45) {
                // Held for a tick, as a press of the space bar is: jumping reads the key being down, not a click.
                ctx.getInput().holdKey(o -> o.keyJump);
                ctx.waitTick();
                ctx.getInput().releaseKey(o -> o.keyJump);
                jumped = true;
                double[] after = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.onGround() ? 1 : 0});
                if (after[1] > 0) {
                    lastGroundX = after[0];
                } else {
                    wasOnGround = true;
                }
            }
            if (pressing && !shot && onGround && at[0] >= -10) {
                ctx.getInput().pressKey(key);
                shot = true;
            }
            if (at[0] > 20 || at[1] < groundY - 0.9) {
                break;
            }
        }
        ctx.getInput().releaseKey(o -> o.keySprint);
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.waitTicks(30);
        return new RouteRun(takeoffs, lowest < groundY - 0.5, bonzoStart, lowest);
    }

    private void jumpRingShape(ClientGameTestContext ctx, boolean square) {
        Scenario.run(ctx, square ? "49-flawzer-jumpring-square" : "48-flawzer-jumpring-circle",
                (server, s) -> runway(TestMap.on(server)).survival().clearInventory().spawn(-55.5, 0.5, -90f).build(),
                (server, s) -> {
                    double groundY = s.playerPosition()[1];
                    double ringX = -40;
                    double ringZ = 0.5 - 1.9;
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        FlawzerConfig.INSTANCE.jumpRings = true;
                        FlawzerConfig.INSTANCE.squareJumpRings = square;
                        FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(ringX, groundY, ringZ, 2.0));
                    });
                    double pathZ = s.playerPosition()[2];
                    ctx.getInput().holdKey(o -> o.keyUp);
                    double firstJumpX = Double.NaN;
                    boolean wasOnGround = true;
                    for (int tick = 0; tick < 300; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{
                                mc.player.getX(), mc.player.getY(), mc.player.onGround() ? 1 : 0});
                        boolean onGround = at[2] > 0;
                        if (wasOnGround && !onGround && at[1] > groundY && Double.isNaN(firstJumpX)) {
                            firstJumpX = at[0];
                        }
                        wasOnGround = onGround;
                        if (at[0] > ringX + 6) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(10);
                    s.log(String.format(Locale.ROOT, "%s jump ring (centre %.1f blocks off the path, radius 2): first jump"
                            + " at x=%.2f (ring centre x=%.1f, its side at %.1f)", square ? "square" : "circle",
                            Math.abs(pathZ - ringZ), firstJumpX, ringX, ringX - 2));
                    if (Math.abs(Math.abs(pathZ - ringZ) - 1.9) > 0.05) {
                        throw new AssertionError("premise: the path is not 1.9 blocks from the ring centre: " + pathZ);
                    }
                    if (Double.isNaN(firstJumpX)) {
                        throw new AssertionError("the ring never jumped");
                    }
                    if (square ? firstJumpX > ringX - 1.4 : firstJumpX < ringX - 1.0 || firstJumpX > ringX + 0.8) {
                        throw new AssertionError((square ? "square" : "circle") + " ring: first jump at x=" + firstJumpX
                                + ", expected " + (square ? "at its side (x <= " + (ringX - 1.4) + ")"
                                : "near its middle (x " + (ringX - 1.0) + " .. " + (ringX + 0.8) + ")"));
                    }
                    s.assertDetectorWorks();
                });
    }

    private void jumpRingRejump(ClientGameTestContext ctx) {
        Scenario.run(ctx, "55-flawzer-jumpring-rejump-delay",
                (server, s) -> runway(TestMap.on(server)).survival().clearInventory().spawn(-55.5, 0.5, -90f).build(),
                (server, s) -> {
                    double groundY = s.playerPosition()[1];
                    double ringX = -40;
                    double radius = 8;
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        FlawzerConfig.INSTANCE.jumpRings = true;
                        FlawzerConfig.INSTANCE.jumpRejumpDelay = 20;
                        FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(ringX, groundY, 0.5, radius));
                    });
                    ctx.getInput().holdKey(o -> o.keyUp);
                    List<Integer> jumpTicks = new ArrayList<>();
                    List<Double> jumpX = new ArrayList<>();
                    boolean wasOnGround = true;
                    for (int tick = 0; tick < 400; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{
                                mc.player.getX(), mc.player.getY(), mc.player.onGround() ? 1 : 0});
                        boolean onGround = at[2] > 0;
                        if (wasOnGround && !onGround && at[1] > groundY) {
                            jumpTicks.add(tick);
                            jumpX.add(at[0]);
                        }
                        wasOnGround = onGround;
                        if (at[0] > ringX + radius + 5) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(10);
                    int minGap = Integer.MAX_VALUE;
                    for (int i = 1; i < jumpTicks.size(); i++) {
                        minGap = Math.min(minGap, jumpTicks.get(i) - jumpTicks.get(i - 1));
                    }
                    StringBuilder where = new StringBuilder();
                    for (int i = 0; i < jumpTicks.size(); i++) {
                        where.append(String.format(Locale.ROOT, " t%d x=%.1f;", jumpTicks.get(i), jumpX.get(i)));
                    }
                    double endX = s.playerPosition()[0];
                    s.log("jump ring re-jump (delay 20, ring x " + (ringX - radius) + ".." + (ringX + radius) + "): "
                            + jumpTicks.size() + " jumps," + where + " fewest ticks between two: "
                            + (jumpTicks.size() > 1 ? minGap : "-") + "; ended at x=" + String.format(Locale.ROOT, "%.1f", endX));
                    if (endX < ringX + radius) {
                        throw new AssertionError("premise: did not walk through the ring (ended at x=" + endX + ")");
                    }
                    if (jumpTicks.size() < 3) {
                        throw new AssertionError("expected several jumps in the ring (re-jump on landing); got " + jumpTicks.size());
                    }
                    if (jumpX.get(0) > ringX - radius + 1.0) {
                        throw new AssertionError("the first jump was not at the ring's entrance: x=" + jumpX.get(0));
                    }
                    if (minGap < 20 || minGap > 23) {
                        throw new AssertionError("Re-jump delay 20: jumps " + minGap + " ticks apart");
                    }
                    for (double x : jumpX) {
                        if (x < ringX - radius - 0.5 || x > ringX + radius + 0.5) {
                            throw new AssertionError("a jump outside the ring at x=" + x);
                        }
                    }
                    s.assertDetectorWorks();
                });
    }

    /**
     * Jump rings along +x: every ring jumps you as you step in (the first jump in it within a step or two of its
     * entrance); any more jumps in it are re-jumps after landing back inside, at least Re-jump delay ticks apart; and no
     * jump outside a ring. {@code jumps} holds each jump's {x, tick} at its first tick in the air.
     */
    private static void checkRingJumps(Scenario s, List<double[]> jumps, double[] ringX, double radius, double step,
                                       int delay) {
        double slack = 2 * step + 0.2;
        int[] count = new int[ringX.length];
        double[] lastTick = new double[ringX.length];
        StringBuilder per = new StringBuilder();
        for (double[] j : jumps) {
            int ring = -1;
            for (int i = 0; i < ringX.length; i++) {
                if (j[0] >= ringX[i] - radius - slack && j[0] <= ringX[i] + radius + slack) {
                    ring = i;
                }
            }
            if (ring < 0) {
                throw new AssertionError(String.format(Locale.ROOT, "a jump outside every ring at x=%.2f", j[0]));
            }
            if (count[ring] == 0) {
                if (j[0] > ringX[ring] - radius + slack) {
                    throw new AssertionError(String.format(Locale.ROOT, "ring at x=%.1f: first jump at x=%.2f, not at its"
                            + " entrance (x=%.1f)", ringX[ring], j[0], ringX[ring] - radius));
                }
            } else if (j[1] - lastTick[ring] < delay) {
                throw new AssertionError(String.format(Locale.ROOT, "ring at x=%.1f: re-jump %.0f ticks after the last,"
                        + " under Re-jump delay %d", ringX[ring], j[1] - lastTick[ring], delay));
            }
            count[ring]++;
            lastTick[ring] = j[1];
        }
        for (int i = 0; i < ringX.length; i++) {
            per.append(count[i]).append(i + 1 < ringX.length ? "/" : "");
            if (count[i] == 0) {
                throw new AssertionError(String.format(Locale.ROOT, "the ring at x=%.1f never jumped", ringX[i]));
            }
        }
        s.log("jumps per ring " + per + ": each at its entrance first; re-jumps (landing back inside) at least " + delay
                + " ticks apart");
    }

    // ---------------------------------------------------------------------------------------- Bonzo rings

    /** Walk through five bonzo rings aimed at the ground: each one must snap the aim, use the staff and bounce. */
    private void bonzoRings(ClientGameTestContext ctx, String name, int turnTicks) {
        Scenario.run(ctx, name,
                (server, s) -> runway(TestMap.on(server))
                        .survival()
                        .clearInventory()
                        .command(GIVE_FILLER)
                        .command(GIVE_STAFF)
                        .spawn(-55.5, 0.5, -90f)
                        .build(),
                (server, s) -> {
                    setUpAutoBonzo(ctx, s);
                    double groundY = s.playerPosition()[1];
                    // 30 blocks apart, so each bounce lands well before the next ring.
                    double[] ringX = {-40, -10, 20, 50, 80};
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        FlawzerConfig.INSTANCE.autoBonzo = true;
                        FlawzerConfig.INSTANCE.bonzoRings = true;
                        FlawzerConfig.INSTANCE.bonzoTurnTicks = turnTicks;
                        for (double x : ringX) {
                            // Yaw -90 keeps the player going along +x; pitch 90 shoots straight into the ground.
                            FlawzerConfig.INSTANCE.rings.add(JumpRings.Ring.bonzo(x, groundY, 0.5, 1.5, -90f, 90f));
                        }
                    });

                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.getInput().holdKey(o -> o.keyUp);
                    int bounces = 0;
                    boolean airborne = false;
                    for (int tick = 0; tick < 900; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY()});
                        if (!airborne && at[1] > groundY + 1.0) {
                            airborne = true;
                            bounces++;
                            s.log(String.format(Locale.ROOT, " bounce %d at x=%.1f (tick %d)", bounces, at[0], tick));
                        } else if (airborne && at[1] < groundY + 0.01) {
                            airborne = false;
                        }
                        if (at[0] > 95 && !airborne) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(30);
                    ctx.runOnClient(mc -> PacketTrace.stop());

                    double endX = s.playerPosition()[0];
                    long serverBounces = server.since().stream().filter(l -> l.contains("bonzo bounce")).count();
                    s.log(String.format(Locale.ROOT, "ended at x=%.1f, %d bounces seen, %d sent by the server",
                            endX, bounces, serverBounces));
                    if (endX < 90) {
                        throw new AssertionError("ended at x=" + endX + " — did not walk through every ring");
                    }
                    assertBonzoPackets(s, ringX.length);
                    if (bounces != ringX.length || serverBounces != ringX.length) {
                        throw new AssertionError(ringX.length + " rings but " + bounces + " client bounces / "
                                + serverBounces + " server bounces");
                    }
                    s.assertDetectorWorks();
                });
    }

    // ------------------------------------------------------------------------------- SkyBlock speed 100-700

    /**
     * Sprint down a long runway through jump rings with SkyBlock Speed {@code speed} (100 = vanilla walking,
     * so the movement_speed attribute is speed / 1000). Rings are spaced so the player lands before the next.
     */
    private void jumpRingsAtSpeed(ClientGameTestContext ctx, int speed) {
        String name = String.format(Locale.ROOT, "7%d-flawzer-jumpring-speed%d", speed / 100, speed);
        double k = speed / 100.0;
        double spacing = 10 + 4 * k;
        double radius = 2.5;
        double[] ringX = new double[5];
        for (int i = 0; i < ringX.length; i++) {
            ringX[i] = -30 + spacing * i;
        }
        double lastEdge = ringX[ringX.length - 1] + radius;
        Scenario.run(ctx, name,
                (server, s) -> runway(TestMap.on(server))
                        .survival()
                        .clearInventory()
                        .command(speedCommand(speed))
                        .spawn(-55.5, 0.5, -90f)
                        .build(),
                (server, s) -> {
                    double groundY = s.playerPosition()[1];
                    double attr = ctx.computeOnClient(mc -> mc.player.getAttributeValue(
                            net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED));
                    if (Math.abs(attr - speed / 1000.0) > 1e-6) {
                        throw new AssertionError("client movement_speed is " + attr + ", expected " + speed / 1000.0
                                + " — the speed was not applied");
                    }
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        for (double x : ringX) {
                            FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(x, groundY, 0.5, radius));
                        }
                        FlawzerConfig.INSTANCE.jumpRings = true;
                    });

                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    int jumps = 0;
                    List<double[]> ringJumps = new ArrayList<>();
                    boolean wasOnGround = true;
                    double groundStep = 0;
                    int groundSteps = 0;
                    double lastX = s.playerPosition()[0];
                    for (int tick = 0; tick < 600; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{
                                mc.player.getX(), mc.player.getY(), mc.player.onGround() ? 1 : 0});
                        boolean onGround = at[2] > 0;
                        if (onGround && wasOnGround && tick > 20) {
                            groundStep = Math.max(groundStep, at[0] - lastX);
                            groundSteps++;
                        }
                        if (wasOnGround && !onGround && at[1] > groundY) {
                            jumps++;
                            s.log(String.format(Locale.ROOT, " jump %d at x=%.2f (tick %d)", jumps, at[0], tick));
                            ringJumps.add(new double[]{at[0], tick});
                        }
                        wasOnGround = onGround;
                        lastX = at[0];
                        if (at[0] > lastEdge + 15 && onGround) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(30);

                    double endX = s.playerPosition()[0];
                    long passed = Arrays.stream(ringX).filter(x -> x + radius < endX).count();
                    s.log(String.format(Locale.ROOT, "speed %d: top ground speed %.3f blocks/tick, %d ring edges crossed, %d jumps",
                            speed, groundStep, passed, jumps));
                    // Vanilla sprinting on the ground is ~0.28 blocks/tick at speed 100; prove the speed is real.
                    if (groundStep < 0.25 * k) {
                        throw new AssertionError("top ground speed " + groundStep + " blocks/tick is too low for speed "
                                + speed + " — the run was not at that speed");
                    }
                    if (passed < ringX.length) {
                        throw new AssertionError("only crossed " + passed + " of " + ringX.length + " rings");
                    }
                    checkRingJumps(s, ringJumps, ringX, radius, groundStep, 5);
                    s.assertDetectorWorks();
                });
    }

    // ------------------------------------------------------------------------------------- Bonzo bounce

    /**
     * AutoBonzo while sprinting at SkyBlock Speed {@code speed}: each press aims at the ground and uses the staff,
     * and the test server's Bonzo stand-in (testmod BonzoStaff) throws the player up and forward, as Hypixel does.
     */
    private void autoBonzoBounce(ClientGameTestContext ctx, int speed) {
        String name = String.format(Locale.ROOT, "8%d-flawzer-bonzo-bounce-speed%d", speed / 100, speed);
        Scenario.run(ctx, name,
                (server, s) -> runway(TestMap.on(server))
                        .survival()
                        .clearInventory()
                        .command(GIVE_FILLER)
                        .command(GIVE_STAFF)
                        .command(speedCommand(speed))
                        .spawn(-55.5, 0.5, -90f)
                        .build(),
                (server, s) -> {
                    KeyMapping key = setUpAutoBonzo(ctx, s);
                    double groundY = s.playerPosition()[1];
                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    ctx.waitTicks(20);
                    int presses = 4;
                    int bounced = 0;
                    for (int i = 0; i < presses; i++) {
                        double[] before = s.playerPosition();
                        ctx.getInput().pressKey(key);
                        double peak = before[1];
                        double maxVy = 0;
                        // Up to 3 s for the aim, the shot, the bounce and the landing.
                        int tookOff = -1;
                        int fired = -1;
                        boolean wasGround = true;
                        for (int t = 0; t < 60; t++) {
                            ctx.waitTick();
                            double[] at = ctx.computeOnClient(mc -> new double[]{
                                    mc.player.getY(), mc.player.getDeltaMovement().y, mc.player.onGround() ? 1 : 0,
                                    mc.player.getInventory().getSelectedSlot()});
                            // The slot flips to the staff at the press and back the tick it fires.
                            if (fired < 0 && t > 0 && at[3] == 0) {
                                fired = t;
                            }
                            if (tookOff < 0 && wasGround && at[2] == 0) {
                                tookOff = t;
                            }
                            wasGround = at[2] > 0;
                            peak = Math.max(peak, at[0]);
                            maxVy = Math.max(maxVy, at[1]);
                            if (t > 2 * TURN_TICKS + 6 && at[2] > 0) {
                                break;
                            }
                        }
                        double[] after = s.playerPosition();
                        double rise = peak - groundY;
                        s.log(String.format(Locale.ROOT, " bounce %d: took off tick %d, fired tick %d (%d before), "
                                + "rose %.2f, max vy %.2f, %.1f blocks forward",
                                i + 1, tookOff, fired, fired - tookOff, rise, maxVy, after[0] - before[0]));
                        // A plain jump peaks at 1.25; only the blast goes higher.
                        if (rise > 1.4) {
                            bounced++;
                        }
                        ctx.waitTicks(10);
                    }
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    ctx.waitTicks(40);

                    long serverBounces = server.since().stream().filter(l -> l.contains("bonzo bounce")).count();
                    int received = PacketTrace.received("set_entity_motion");
                    s.log("speed " + speed + ": " + bounced + "/" + presses + " bounces seen on the client, "
                            + serverBounces + " sent by the server, " + received + " set_entity_motion received");
                    assertBonzoPackets(s, presses);
                    if (bounced != presses || serverBounces != presses) {
                        throw new AssertionError(presses + " presses but " + bounced + " client bounces / "
                                + serverBounces + " server bounces — the staff did not bounce every time");
                    }
                    s.assertDetectorWorks();
                });
    }

    // ----------------------------------------------------------------------------------- gaps with Bonzo

    /**
     * Sprint at SkyBlock Speed {@code speed} over void gaps of 6, 8, 10 and 12 blocks. Before each gap a bonzo ring
     * (aimed at {@code pitch}) makes the mod jump and fire the staff in the air, started early by the mod's own
     * look-ahead; a jump ring on the edge jumps if the player is still on the ground there. A fall is counted, and the SERVER puts the player back on the far side (a legitimate teleport),
     * so every gap is tried. The verdict is the anticheat's; how many gaps were cleared is the measurement.
     */
    private void gapRun(ClientGameTestContext ctx, int speed, float pitch) {
        String name = String.format(Locale.ROOT, "9%d-flawzer-gap-pitch%d-speed%d", speed / 100, (int) pitch, speed);
        // Where the shot should go off: just before the edge, or a few blocks earlier when aiming ahead. No speed
        // adjustment here: the MOD starts the shot early by its own look-ahead, which is what is under test.
        double bonzoBefore = pitch >= 70 ? 1.2 : 4.0;
        // All longer than 4 blocks, widening, so the run shows where the bounce stops being enough.
        int[] gapWidths = {6, 8, 10, 12};
        int[] gapStart = {0, 70, 140, 210};
        Scenario.run(ctx, name,
                (server, s) -> {
                    TestMap map = runway(TestMap.on(server));
                    for (int i = 0; i < gapStart.length; i++) {
                        map.fill(gapStart[i], TestMap.GROUND_Y, -6, gapStart[i] + gapWidths[i] - 1, TestMap.GROUND_Y, 6, "air");
                    }
                    map.survival()
                            .clearInventory()
                            .command(GIVE_FILLER)
                            .command(GIVE_STAFF)
                            .command(speedCommand(speed))
                            .spawn(-55.5, 0.5, -90f)
                            .build();
                },
                (server, s) -> {
                    setUpAutoBonzo(ctx, s);
                    double groundY = s.playerPosition()[1];
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        FlawzerConfig c = FlawzerConfig.INSTANCE;
                        c.autoBonzo = true;
                        c.bonzoRings = true;
                        c.bonzoJump = true;
                        c.jumpRings = true;
                        for (int g : gapStart) {
                            // Bonzo ring where the shot should fire (the mod jumps, then fires in the air), plus a
                            // jump ring on the edge in case the player is still on the ground there.
                            c.rings.add(JumpRings.Ring.bonzo(g - bonzoBefore, groundY, 0.5, 1.0, -90f, pitch));
                            c.rings.add(new JumpRings.Ring(g - 2.4, groundY, 0.5, 2.3));
                        }
                    });

                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    int cleared = 0;
                    int fell = 0;
                    int next = 0;   // index of the next gap ahead
                    double peak = groundY;
                    for (int tick = 0; tick < 1200 && next < gapStart.length; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY()});
                        peak = Math.max(peak, at[1]);
                        int far = gapStart[next] + gapWidths[next];
                        if (at[1] < groundY - 2.5) {
                            fell++;
                            s.log(String.format(Locale.ROOT, " gap %d (%d blocks): FELL at x=%.1f (peak +%.2f)",
                                    next + 1, gapWidths[next], at[0], peak - groundY));
                            // Server-side teleport: what a real server does after a fall, not a client cheat.
                            server.command(String.format(Locale.ROOT, "tp @p %d.5 %d 0.5 -90 0", far + 3, (int) groundY));
                            ctx.waitTicks(40);
                            next++;
                            peak = groundY;
                        } else if (at[0] > far + 0.5 && at[1] >= groundY - 0.01 && at[1] < groundY + 0.01) {
                            cleared++;
                            s.log(String.format(Locale.ROOT, " gap %d (%d blocks): cleared, landed at x=%.1f (peak +%.2f)",
                                    next + 1, gapWidths[next], at[0], peak - groundY));
                            next++;
                            peak = groundY;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(40);
                    ctx.runOnClient(mc -> PacketTrace.stop());

                    long shots = server.since().stream().filter(l -> l.contains("bonzo shot")).count();
                    long bounces = server.since().stream().filter(l -> l.contains("bonzo bounce")).count();
                    s.log("speed " + speed + ": " + cleared + " gaps cleared, " + fell + " fell; " + shots
                            + " balloons fired, " + bounces + " bounced the player");
                    // How far the explosion was from the player each time it missed (range is 2 blocks).
                    server.since().stream().filter(l -> l.contains("out of range"))
                            .forEach(l -> s.log("  miss: " + l.substring(l.indexOf("bonzo blast"))));
                    if (cleared + fell != gapStart.length) {
                        throw new AssertionError("only reached " + (cleared + fell) + " of " + gapStart.length
                                + " gaps — the run did not happen");
                    }
                    if (PacketTrace.sent("use_item") < gapStart.length) {
                        throw new AssertionError("the staff was used " + PacketTrace.sent("use_item") + " times for "
                                + gapStart.length + " bonzo rings");
                    }
                    assertNoSameTickSwap(s);
                    s.assertDetectorWorks();
                });
    }

    // ---------------------------------------------------------------------------------------- Edge rings

    /**
     * Sprint along a runway with three gaps and an edge ring before each, plus one more edge ring on solid ground as a
     * control. Every gap must be jumped from its edge, never a fall, and no jump in the control ring.
     *
     * @param speed      SkyBlock Speed (0 = vanilla)
     * @param distance   Edge distance setting
     * @param ringBefore how far before the gap's edge the ring's centre is; with {@code radius} below it, the edge is
     *                   outside the ring, so the ring must stay armed from walking in to the edge
     * @param strict     the takeoff must have the front of the hitbox at least {@code distance} over the edge and the back
     *                   still on the block; otherwise (fast) it must be no earlier than one step before the edge
     */
    private void edgeRings(ClientGameTestContext ctx, String name, int speed, double distance, double ringBefore,
                           double radius, int gapWidth, int[] gapStart, boolean strict) {
        edgeRings(ctx, name, speed, distance, ringBefore, radius, gapWidth, gapStart, strict, false);
    }

    /** With {@code oneRing}, a single ring centred {@code ringBefore} before the first gap stands for all of them. */
    private void edgeRings(ClientGameTestContext ctx, String name, int speed, double distance, double ringBefore,
                           double radius, int gapWidth, int[] gapStart, boolean strict, boolean oneRing) {
        edgeRings(ctx, name, speed, distance, ringBefore, radius, gapWidth, gapStart, strict, oneRing, distance == 0.0, 5,
                gapStart.length);
    }

    /**
     * @param lastTick      Jump at the last tick
     * @param rejumpDelay   Re-jump delay
     * @param expectedJumps fewer than the gaps: the ring must stop jumping after that many (the Re-jump delay case), and
     *                      the player then falls into the next gap
     */
    private void edgeRings(ClientGameTestContext ctx, String name, int speed, double distance, double ringBefore,
                           double radius, int gapWidth, int[] gapStart, boolean strict, boolean oneRing, boolean lastTick,
                           int rejumpDelay, int expectedJumps) {
        Scenario.run(ctx, name,
                (server, s) -> {
                    TestMap map = runway(TestMap.on(server));
                    for (int g : gapStart) {
                        map.fill(g, TestMap.GROUND_Y, -6, g + gapWidth - 1, TestMap.GROUND_Y, 6, "air");
                    }
                    map.survival().clearInventory();
                    if (speed > 0) {
                        map.command(speedCommand(speed));
                    }
                    map.spawn(-55.5, 0.5, -90f).build();
                },
                (server, s) -> {
                    double groundY = s.playerPosition()[1];
                    double controlX = -48;
                    ctx.runOnClient(mc -> {
                        resetConfig();
                        FlawzerConfig c = FlawzerConfig.INSTANCE;
                        // Jump Rings off: edge rings are their own feature.
                        c.jumpRings = false;
                        c.edgeRings = true;
                        c.edgeDistance = distance;
                        // Edge distance 0: the default, a jump on the last tick with ground. Above 0: Edge distance decides.
                        c.edgeLastTick = lastTick;
                        c.edgeRejumpDelay = rejumpDelay;
                        c.rings.add(JumpRings.Ring.edge(controlX, groundY, 0.5, 1.5));
                        if (oneRing) {
                            c.rings.add(JumpRings.Ring.edge(gapStart[0] - ringBefore, groundY, 0.5, radius));
                        } else {
                            for (int g : gapStart) {
                                c.rings.add(JumpRings.Ring.edge(g - ringBefore, groundY, 0.5, radius));
                            }
                        }
                    });
                    ctx.runOnClient(mc -> PacketTrace.start());
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.getInput().holdKey(o -> o.keySprint);
                    int jumps = 0;
                    int goodTakeoffs = 0;
                    int controlJumps = 0;
                    int earlyTicks = 0;
                    double lowest = groundY;
                    double fastest = 0;
                    boolean wasOnGround = true;
                    double lastGroundX = -55.5;
                    double groundStep = 0;
                    int lastGap = gapStart[gapStart.length - 1];
                    // The closest any tick's position came to each gap's ring centre: farther than the radius means that
                    // ring was stepped over between two ticks.
                    double[] ringClosest = new double[gapStart.length];
                    java.util.Arrays.fill(ringClosest, Double.MAX_VALUE);
                    for (int tick = 0; tick < 600; tick++) {
                        ctx.waitTick();
                        double[] at = ctx.computeOnClient(mc -> new double[]{
                                mc.player.getX(), mc.player.getY(), mc.player.onGround() ? 1 : 0});
                        boolean onGround = at[2] > 0;
                        lowest = Math.min(lowest, at[1]);
                        for (int i = 0; i < gapStart.length; i++) {
                            ringClosest[i] = Math.min(ringClosest[i], Math.abs(at[0] - (gapStart[i] - ringBefore)));
                        }
                        if (wasOnGround && !onGround && at[1] > groundY) {
                            jumps++;
                            // Where it took off from: the last position on the ground, and that tick's step.
                            double from = lastGroundX;
                            if (Math.abs(from - controlX) < 2.0) {
                                controlJumps++;
                            }
                            String where = "no gap ahead";
                            for (int g : gapStart) {
                                double front = from + 0.3 - g;
                                double back = from - 0.3 - g;
                                if (from > g - 6 && from < g + 1) {
                                    boolean good = back < 0 && (strict ? front >= distance - 0.01
                                            : front > -(groundStep * 1.25 + 0.05));
                                    if (good) {
                                        goodTakeoffs++;
                                    }
                                    // Ticks it could still have stayed on the block: each is a whole step of run-up lost.
                                    // A centimetre of ground left over is the safety margin, not a lost tick.
                                    int early = back < -0.01 && groundStep > 0.01 ? (int) Math.floor((-back - 0.01) / groundStep) : 0;
                                    earlyTicks += early;
                                    where = String.format(Locale.ROOT, "edge x=%d: hitbox front %+.2f, back %+.2f past it, "
                                            + "step %.2f, %d tick(s) early%s", g, front, back, groundStep, early,
                                            good ? "" : "  <- not at the edge");
                                }
                            }
                            s.log(String.format(Locale.ROOT, " jump %d from x=%.2f (tick %d): %s", jumps, from, tick, where));
                        }
                        if (onGround) {
                            groundStep = at[0] - lastGroundX;
                            fastest = Math.max(fastest, groundStep);
                            lastGroundX = at[0];
                        }
                        wasOnGround = onGround;
                        if (at[0] > lastGap + 20 || at[1] < groundY - 3) {
                            break;
                        }
                    }
                    ctx.getInput().releaseKey(o -> o.keySprint);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    ctx.waitTicks(20);
                    ctx.runOnClient(mc -> PacketTrace.stop());
                    // Everything the client sent during the run: only movement, inputs (the jump key, held keys) and
                    // idle traffic. Anything else is a packet the edge rings had no business sending.
                    java.util.Map<String, Integer> sent = new java.util.TreeMap<>();
                    for (int t = 0; t < PacketTrace.tickCount(); t++) {
                        for (String packet : PacketTrace.sentOn(t)) {
                            sent.merge(packet, 1, Integer::sum);
                        }
                    }
                    java.util.Set<String> allowed = java.util.Set.of("move_player_pos", "move_player_rot",
                            "move_player_pos_rot", "move_player_status_only", "client_tick_end", "player_input",
                            "player_command", "keep_alive", "pong", "chunk_batch_received");
                    List<String> extra = sent.keySet().stream().filter(k -> !allowed.contains(k)).toList();
                    int skipped = 0;
                    if (!oneRing) {
                        for (double closest : ringClosest) {
                            if (closest > radius) {
                                skipped++;
                            }
                        }
                    }
                    s.log("packets sent during the run: " + sent + (extra.isEmpty() ? " (movement, inputs and idle only)"
                            : "; UNEXPECTED: " + extra) + "; rings no tick landed in (stepped over): " + skipped
                            + " of " + gapStart.length);
                    if (!extra.isEmpty()) {
                        throw new AssertionError("edge rings sent packets other than movement and inputs: " + extra);
                    }
                    if (radius < 0.5 && skipped == 0) {
                        throw new AssertionError("premise: no tiny ring was stepped over between ticks");
                    }
                    double endX = s.playerPosition()[0];
                    s.log(String.format(Locale.ROOT, "edge rings (speed %d, edge distance %.2f, ring %.1f before the edge, radius "
                            + "%.1f): ended at x=%.1f, fastest %.2f blocks/tick on the ground, %d jumps, %d from the edge "
                            + "of a gap, %d in the control ring, lowest y %.2f (ground %.2f), %d tick(s) early in all", speed, distance,
                            ringBefore, radius, endX, fastest, jumps, goodTakeoffs, controlJumps, lowest, groundY, earlyTicks));
                    if (expectedJumps < gapStart.length) {
                        int stopAt = gapStart[expectedJumps];
                        s.log("re-jump delay " + rejumpDelay + ": " + jumps + " jump(s), fell at the gap at x=" + stopAt + ": "
                                + (lowest < groundY - 0.5 && endX < stopAt + gapWidth + 1));
                        if (jumps != expectedJumps || goodTakeoffs != expectedJumps || lowest >= groundY - 0.5) {
                            throw new AssertionError("Re-jump delay " + rejumpDelay + ": expected " + expectedJumps
                                    + " jump(s) from an edge and then a fall; got " + jumps + " jumps, lowest y " + lowest);
                        }
                        s.assertDetectorWorks();
                        return;
                    }
                    if (endX < lastGap + 5) {
                        throw new AssertionError("only reached x=" + endX + " — the run did not cross the gaps");
                    }
                    if (lowest < groundY - 0.5) {
                        throw new AssertionError("fell into a gap (lowest y " + lowest + ")");
                    }
                    if (controlJumps != 0) {
                        throw new AssertionError(controlJumps + " jump(s) in the edge ring on solid ground");
                    }
                    if (lastTick && earlyTicks != 0) {
                        throw new AssertionError("Jump at the last tick: " + earlyTicks + " tick(s) early in all, expected 0");
                    }
                    if (goodTakeoffs != gapStart.length || jumps != gapStart.length) {
                        throw new AssertionError("expected " + gapStart.length + " jumps, each from a gap's edge; got "
                                + jumps + " jumps, " + goodTakeoffs + " from an edge");
                    }
                    s.assertDetectorWorks();
                });
    }

    /** A 13-wide runway from x=-60 to x=500 at the ground layer, cleared above, in segments the fill can take. */
    private static TestMap runway(TestMap map) {
        for (int x = -60; x < 500; x += 100) {
            int to = Math.min(x + 99, 500);
            map.fill(x, TestMap.GROUND_Y, -6, to, TestMap.GROUND_Y, 6, "smooth_stone")
                    .fill(x, TestMap.GROUND_Y + 1, -6, to, TestMap.GROUND_Y + 12, 6, "air");
        }
        return map.catchFloor(140);
    }

    /** SkyBlock Speed to the vanilla attribute: 100 Speed = 0.1 (vanilla walking). */
    private static String speedCommand(int speed) {
        return String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.3f", speed / 1000.0);
    }

    // ---------------------------------------------------------------------------------------------- shared

    /**
     * Every scenario starts from the same config: no rings, every feature off. The client JVM (and with it
     * the mod's config) carries over between scenarios, so nothing may be trusted from the last one.
     */
    private static void resetConfig() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.rings.clear();
        c.jumpRings = false;
        c.bonzoRings = false;
        c.autoBonzo = false;
        c.showRings = false;
        c.infoHud = false;
        c.bonzoJump = false;
        c.bonzoTurnTicks = TURN_TICKS;
        c.bonzoEarlyTicks = EARLY_TICKS;
        c.jumpRejumpDelay = 5;
        c.edgeRejumpDelay = 5;
        c.squareJumpRings = false;
        c.squareEdgeRings = false;
        c.ringSetsOn = true;
        c.ringSetsOff.clear();
        c.ringSet = "main";
        c.ringSets.clear();
        c.ringSets.add("main");
        dev.flawzer.addons.feature.RouteRecorder.stop();
    }
}
