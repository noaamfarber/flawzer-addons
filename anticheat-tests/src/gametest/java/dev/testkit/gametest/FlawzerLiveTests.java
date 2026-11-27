package dev.testkit.gametest;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.testkit.harness.Disconnects;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Live runs on a public anticheat test server, signed in with the user's own Minecraft account (DevAuth Neo; the
 * user signs in, never this code). Only with {@code -Plive}: a normal or full run never connects anywhere but the
 * local test server.
 *
 * <p>{@value #EXPLORE}: join, record what the server shows (chat, sidebar, where you are, what you hold, the commands
 * the server offers for tab completion, named entities around you, four screenshots) and leave, without moving, sending
 * a command or using anything. It is how the next live scenarios learn where and how they can test a feature. The
 * server's resource pack is declined up front.
 */
public class FlawzerLiveTests implements FabricClientGameTest {
    static final String HOST = "modern.anticheat-test.com";
    static final String EXPLORE = "98-flawzer-live-explore";
    static final String MENUS = "97-flawzer-live-menus";
    static final String LONGJUMP_MAP = "96-flawzer-live-longjump-map";
    static final String RINGS = "95-flawzer-live-rings";
    static final String RECORD = "94-flawzer-live-record";
    /** The anticheats the ring test runs under, one at a time, by their names in the server's selector. */
    static final List<String> ANTICHEATS = System.getProperty("testkit.live.acs", "").isBlank()
            ? List.of("Grim", "Vulcan", "Intave", "Matrix", "NCP", "Spartan", "Themis", "FairPlay")
            : List.of(System.getProperty("testkit.live.acs").split(","));

    private static final List<String> chat = new CopyOnWriteArrayList<>();
    private static boolean hooked;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Boolean.getBoolean("testkit.live")) {
            return;
        }
        hookChat();
        if (!Scenario.skip(EXPLORE)) {
            live(ctx, EXPLORE, () -> explore(ctx));
        }
        if (!Scenario.skip(MENUS)) {
            live(ctx, MENUS, () -> menus(ctx));
        }
        if (!Scenario.skip(LONGJUMP_MAP)) {
            live(ctx, LONGJUMP_MAP, () -> mapWarp(ctx, "longjump"));
        }
        if (!Scenario.skip(RINGS)) {
            live(ctx, RINGS, () -> rings(ctx));
        }
        if (!Scenario.skip(RECORD)) {
            live(ctx, RECORD, () -> record(ctx));
        }
    }

    /** Signed in, joined, the body, left: a failure is recorded and the next live scenario still runs. */
    private static void live(ClientGameTestContext ctx, String name, Runnable body) {
        SuiteVerdict.expect(name);
        try {
            // A dev client without a sign-in plays as an offline profile, whose UUID is name-based (version 3); a
            // real Minecraft account's is random (version 4).
            String user = ctx.computeOnClient(mc -> mc.getUser().getName());
            int uuidVersion = ctx.computeOnClient(mc -> mc.getUser().getProfileId().version());
            log("signed in as " + user + (uuidVersion == 4 ? " (Minecraft account)" : " (offline profile)"));
            if (uuidVersion != 4) {
                throw new AssertionError("[" + name + "] not signed in with a Minecraft account (" + user + " is an "
                        + "offline profile): DevAuth Neo did not sign in, so the server would refuse the connection");
            }
            ctx.runOnClient(mc -> {
                mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            });
            ctx.getInput().resizeWindow(1280, 720);
            try {
                connect(ctx);
                ctx.waitTicks(100);
                body.run();
                SuiteVerdict.finished(name);
            } finally {
                disconnect(ctx);
            }
        } catch (AssertionError | RuntimeException failure) {
            SuiteVerdict.fail(FlawzerLiveTests.class.getSimpleName(), failure);
        }
    }

    private static void explore(ClientGameTestContext ctx) {
        ctx.waitTicks(100);
        report(ctx);
        commands(ctx);
        namedEntities(ctx);
        for (int yaw = 0; yaw < 360; yaw += 90) {
            float y = yaw;
            ctx.runOnClient(mc -> {
                mc.player.setYRot(y);
                mc.player.setXRot(10f);
            });
            ctx.waitTicks(10);
            log("screenshot " + ctx.takeScreenshot("live-explore-yaw-" + yaw));
        }
        ctx.waitTicks(100);
        log("chat while connected (" + chat.size() + " lines):");
        chat.forEach(line -> log("  | " + line));
    }

    /**
     * {@value #MENUS}: two plain player commands, "/anticheat" with no name (which anticheats there are) and "/warps"
     * (where you can go), recording what each answers in chat and, if it opens a menu, its title and items and a
     * screenshot. Nothing in a menu is clicked; it is closed the way Escape closes it.
     */
    private static void menus(ClientGameTestContext ctx) {
        for (String command : List.of("anticheat", "warps")) {
            chat.clear();
            ctx.runOnClient(mc -> mc.player.connection.sendCommand(command));
            ctx.waitTicks(40);
            log("/" + command + " answered in chat (" + chat.size() + " lines):");
            chat.forEach(line -> log("  | " + line));
            log("/" + command + " screen: " + ctx.computeOnClient(FlawzerLiveTests::describeScreen));
            log("screenshot " + ctx.takeScreenshot("live-menus-" + command));
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
                    mc.player.closeContainer();
                } else if (mc.gui.screen() != null) {
                    mc.gui.setScreen(null);
                }
            });
            ctx.waitTicks(20);
        }
    }

    /**
     * {@value #LONGJUMP_MAP}: "/warp longjump", then where it put you, a top-down map of the ground around you and the
     * signs near it, and one screenshot. No movement. Map, 41 x 41 blocks, north at the top, you at '@': '^' a block at
     * foot or head height, '#' ground right under foot, '1' to '9' the ground that many blocks lower, '.' nothing within
     * 10 blocks down.
     */
    private static void mapWarp(ClientGameTestContext ctx, String warp) {
        chat.clear();
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp " + warp));
        ctx.waitTicks(60);
        log("/warp " + warp + " answered: " + String.join(" / ", chat));
        log(ctx.computeOnClient(mc -> String.format(Locale.ROOT, "at %.2f %.2f %.2f, on ground %s",
                mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.onGround())));
        String grid = ctx.computeOnClient(mc -> {
            net.minecraft.core.BlockPos feet = mc.player.blockPosition();
            StringBuilder out = new StringBuilder();
            out.append(String.format(Locale.ROOT, "\n    x %d..%d (left to right), z %d..%d (top to bottom), feet y %d",
                    feet.getX() - 20, feet.getX() + 20, feet.getZ() - 20, feet.getZ() + 20, feet.getY()));
            for (int dz = -20; dz <= 20; dz++) {
                out.append("\n    ");
                for (int dx = -20; dx <= 20; dx++) {
                    if (dx == 0 && dz == 0) {
                        out.append('@');
                        continue;
                    }
                    net.minecraft.core.BlockPos at = feet.offset(dx, 0, dz);
                    if (solid(mc, at) || solid(mc, at.above())) {
                        out.append('^');
                        continue;
                    }
                    char c = '.';
                    for (int down = 1; down <= 10; down++) {
                        if (solid(mc, at.below(down))) {
                            c = down == 1 ? '#' : (char) ('0' + Math.min(9, down - 1));
                            break;
                        }
                    }
                    out.append(c);
                }
            }
            return out.toString();
        });
        log("ground around " + warp + ":" + grid);
        log("signs within 30 blocks:" + ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            net.minecraft.core.BlockPos feet = mc.player.blockPosition();
            for (net.minecraft.core.BlockPos pos : net.minecraft.core.BlockPos.betweenClosed(feet.offset(-30, -6, -30), feet.offset(30, 6, 30))) {
                if (mc.level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
                    StringBuilder text = new StringBuilder();
                    for (var line : sign.getText(net.minecraft.world.level.block.entity.SignTextSlot.FRONT).getMessages(false)) {
                        String t = ChatFormatting.stripFormatting(line.getString()).trim();
                        if (!t.isEmpty()) {
                            text.append(text.isEmpty() ? "" : " / ").append(t);
                        }
                    }
                    out.append(String.format(Locale.ROOT, "\n    %d %d %d: %s", pos.getX(), pos.getY(), pos.getZ(), text));
                }
            }
            return out.isEmpty() ? " none" : out.toString();
        }));
        ctx.runOnClient(mc -> {
            mc.player.setYRot(0f);
            mc.player.setXRot(25f);
        });
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("live-" + warp + "-south"));
    }

    private static boolean solid(net.minecraft.client.Minecraft mc, net.minecraft.core.BlockPos pos) {
        return !mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty();
    }

    /**
     * {@value #RINGS}: jump and edge rings under each anticheat in {@link #ANTICHEATS}. For each: "/anticheat name"
     * (checked on the sidebar); at the longjump warp, a jump ring 3 blocks ahead, sprinting through it (one jump
     * expected, at its edge); at the fall-5 warp, the nearest ledge found, a smooth turn to face it, an edge ring where
     * you stand, sprinting at the ledge (a jump at the edge expected). Everything the server says during each run, and
     * every time it moved you back (a setback), is logged. The harness only holds forward and sprint and turns smoothly;
     * the jumps are the mod's.
     */
    private static void rings(ClientGameTestContext ctx) {
        StringBuilder summary = new StringBuilder();
        for (String ac : ANTICHEATS) {
            // The server allows one command every few seconds: wait first, and once more if it still says to wait.
            ctx.waitTicks(100);
            chat.clear();
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("anticheat " + ac));
            ctx.waitTicks(40);
            if (String.join(" ", chat).contains("Please wait")) {
                ctx.waitTicks(200);
                chat.clear();
                ctx.runOnClient(mc -> mc.player.connection.sendCommand("anticheat " + ac));
                ctx.waitTicks(40);
            }
            // Picking an anticheat relogs you through the proxy: wait until you are back in a world, then settle.
            ctx.waitFor(mc -> mc.level != null && mc.player != null, 1200);
            ctx.waitTicks(40);
            String shown = sidebarAnticheat(ctx);
            log("== " + ac + ": /anticheat answered " + String.join(" / ", chat) + "; sidebar says " + shown);
            if (!shown.toLowerCase(Locale.ROOT).contains(ac.toLowerCase(Locale.ROOT))) {
                summary.append("\n    ").append(ac).append(": not selected (sidebar says ").append(shown).append("), skipped");
                continue;
            }
            String control = controlRun(ctx);
            String jump = jumpRingRun(ctx);
            String rejump = rejumpRun(ctx);
            String square = squareRun(ctx);
            String edge = edgeRingRun(ctx);
            summary.append("\n    ").append(ac).append(": control (no rings) ").append(control).append("; jump ring ").append(jump).append("; re-jump ").append(rejump)
                    .append("; square ").append(square)
                    .append("; edge ring ").append(edge);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("heal"));
            ctx.waitTicks(20);
        }
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("anticheat Vanilla"));
        // Switching relogs you through the proxy: be back in the world before leaving, so the disconnect is a clean one.
        ctx.waitTicks(40);
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 1200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.rings.clear();
            FlawzerConfig.INSTANCE.jumpRings = false;
        });
        log("ring results:" + summary);
    }

    /** Picks {@code ac} with /anticheat and waits to be back in a world; false if the sidebar does not show it. */
    private static boolean selectAnticheat(ClientGameTestContext ctx, String ac, StringBuilder summary) {
        // The server allows one command every few seconds: wait first, and once more if it still says to wait.
        ctx.waitTicks(100);
        chat.clear();
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("anticheat " + ac));
        ctx.waitTicks(40);
        if (String.join(" ", chat).contains("Please wait")) {
            ctx.waitTicks(200);
            chat.clear();
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("anticheat " + ac));
            ctx.waitTicks(40);
        }
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 1200);
        ctx.waitTicks(40);
        String shown = sidebarAnticheat(ctx);
        log("== " + ac + ": /anticheat answered " + String.join(" / ", chat) + "; sidebar says " + shown);
        if (!shown.toLowerCase(Locale.ROOT).contains(ac.toLowerCase(Locale.ROOT))) {
            summary.append("\n    ").append(ac).append(": not selected (sidebar says ").append(shown).append("), skipped");
            return false;
        }
        return true;
    }

    /**
     * Route recorder, live, under each anticheat, with the Packet Safety HUD on: a control sprint with no rings, then
     * a hand jump recorded and replayed (longjump warp), then an edge jump recorded and replayed (fall-5 ledge). The
     * recorder only reads; the replays are ordinary jump and edge rings. No /fs command is sent: the recorder and the
     * sets are driven directly, so nothing of FSM's reaches the server's chat.
     */
    private static void record(ClientGameTestContext ctx) {
        StringBuilder summary = new StringBuilder();
        for (String ac : ANTICHEATS) {
            if (!selectAnticheat(ctx, ac, summary)) {
                continue;
            }
            ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.packetHud = true);
            int[] before = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.PacketHud.zeroTickCounts());
            String control = controlRun(ctx);
            String jump = recordJumpRun(ctx);
            String edge = recordEdgeRun(ctx);
            int[] after = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.PacketHud.zeroTickCounts());
            summary.append("\n    ").append(ac).append(": control (no rings) ").append(control)
                    .append("\n        recorded jump: ").append(jump)
                    .append("\n        recorded edge: ").append(edge)
                    .append("\n        Packet Safety HUD: ").append(after[0] - before[0]).append(" 0-tick swap(s)");
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("heal"));
            ctx.waitTicks(20);
        }
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("anticheat Vanilla"));
        // Switching relogs you through the proxy: be back in the world before leaving, so the disconnect is a clean one.
        ctx.waitTicks(40);
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 1200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            resetSets();
            FlawzerConfig.INSTANCE.jumpRings = false;
            FlawzerConfig.INSTANCE.packetHud = false;
        });
        log("record results:" + summary);
    }

    private static void resetSets() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        dev.flawzer.addons.feature.RouteRecorder.stop();
        c.rings.clear();
        c.ringSets.clear();
        c.ringSets.add("main");
        c.ringSetsOff.clear();
        c.ringSet = "main";
        c.ringSetsOn = true;
        c.recordRingSize = 1.0;
    }

    private static String setRings(ClientGameTestContext ctx, String set) {
        return ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (var r : FlawzerConfig.INSTANCE.rings) {
                if (r.set.equals(set)) {
                    out.append(r.type).append(' ');
                }
            }
            return out.toString().trim();
        });
    }

    /**
     * Longjump warp, facing north. Record: sprint and jump by hand 3 blocks in. Replay with only the recorded set on and
     * nothing pressed: it should jump at the same spot.
     */
    private static String recordJumpRun(ClientGameTestContext ctx) {
        ctx.waitTicks(100);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp longjump"));
        ctx.waitTicks(40);
        turnTo(ctx, 180f);
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.runOnClient(mc -> {
            resetSets();
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.jumpRings = true;
            c.edgeRings = false;
            c.autoBonzo = false;
            c.showRings = true;
            dev.flawzer.addons.feature.RouteRecorder.start("livejump", mc.player);
        });
        Run recorded = move(ctx, true, 60, 3.0, at -> at[2] < start[2] - 10.0);
        ctx.runOnClient(mc -> dev.flawzer.addons.feature.RouteRecorder.stop());
        String rings = setRings(ctx, "livejump");

        ctx.waitTicks(100);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp longjump"));
        ctx.waitTicks(40);
        turnTo(ctx, 180f);
        ctx.runOnClient(mc -> dev.flawzer.addons.feature.RingSets.useOnly("livejump"));
        Run replay = sprint(ctx, 60, at -> at[2] < start[2] - 10.0);
        ctx.runOnClient(mc -> resetSets());
        String result = String.format(Locale.ROOT, "recorded [%s]; hand jump %.1f blocks in, %d setback(s)%s; replay %d jump(s),"
                + " first %.1f blocks in, %d setback(s)%s", rings, recorded.firstJumpAt, recorded.setbacks, recorded.messages,
                replay.jumps, replay.firstJumpAt, replay.setbacks, replay.messages);
        log("   recorded jump: " + result);
        return result;
    }

    /**
     * fall-5 ledge. Record: an edge ring in "main" jumps you at the ledge. Replay with only the recorded set on: the
     * recorded edge ring should jump you at the ledge.
     */
    private static String recordEdgeRun(ClientGameTestContext ctx) {
        ctx.waitTicks(100);
        double[] ledge = faceLedge(ctx);
        if (ledge == null) {
            log("   recorded edge: no ledge within 12 blocks of the fall-5 warp");
            return "no ledge found at fall-5";
        }
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.runOnClient(mc -> {
            resetSets();
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.add(dev.flawzer.addons.feature.JumpRings.Ring.edge(start[0], start[1], start[2], 1.5));
            c.jumpRings = false;
            c.edgeRings = true;
            c.edgeDistance = 0.0;
            c.edgeLastTick = true;
            c.showRings = true;
            dev.flawzer.addons.feature.RouteRecorder.start("liveedge", mc.player);
        });
        Run recorded = sprint(ctx, 80, at -> at[1] < start[1] - 3.0 && at[3] > 0);
        ctx.runOnClient(mc -> dev.flawzer.addons.feature.RouteRecorder.stop());
        String rings = setRings(ctx, "liveedge");

        ctx.waitTicks(100);
        if (faceLedge(ctx) == null) {
            ctx.runOnClient(mc -> resetSets());
            return "recorded [" + rings + "]; no ledge on the way back";
        }
        ctx.runOnClient(mc -> dev.flawzer.addons.feature.RingSets.useOnly("liveedge"));
        Run replay = sprint(ctx, 80, at -> at[1] < start[1] - 3.0 && at[3] > 0);
        ctx.runOnClient(mc -> resetSets());
        String result = String.format(Locale.ROOT, "recorded [%s] (edge ring in main jumped %d time(s), %d setback(s)%s);"
                + " replay %s, %d setback(s)%s", rings, recorded.jumps, recorded.setbacks, recorded.messages,
                replay.jumps > 0 ? "jumped at the ledge" : "did NOT jump (walked off)", replay.setbacks, replay.messages);
        log("   recorded edge: " + result);
        return result;
    }

    /** fall-5 warp, turned to the nearest ledge (a drop of 2+ blocks within 12 blocks): its {yaw, distance}, or null. */
    private static double[] faceLedge(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp fall-5"));
        ctx.waitTicks(40);
        double[] edge = ctx.computeOnClient(mc -> {
            int[][] steps = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};
            float[] yaws = {0f, 90f, 180f, 270f};
            net.minecraft.core.BlockPos feet = mc.player.blockPosition();
            double[] best = {-1, 99};
            for (int d = 0; d < 4; d++) {
                for (int i = 1; i <= 12; i++) {
                    net.minecraft.core.BlockPos at = feet.offset(steps[d][0] * i, 0, steps[d][1] * i);
                    if (solid(mc, at) || solid(mc, at.above())) {
                        break;
                    }
                    if (!solid(mc, at.below()) && !solid(mc, at.below(2))) {
                        if (i < best[1]) {
                            best = new double[]{yaws[d], i};
                        }
                        break;
                    }
                }
            }
            return best;
        });
        if (edge[0] < 0) {
            return null;
        }
        turnTo(ctx, (float) edge[0]);
        return edge;
    }

    /** The anticheat the server's sidebar names right now. */
    private static String sidebarAnticheat(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Objective objective = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
            if (objective == null) {
                return "no sidebar";
            }
            for (PlayerScoreEntry entry : mc.level.getScoreboard().listPlayerScores(objective)) {
                PlayerTeam team = mc.level.getScoreboard().getPlayersTeam(entry.owner());
                String line = ChatFormatting.stripFormatting(team == null ? entry.owner()
                        : team.getPlayerPrefix().getString() + entry.owner() + team.getPlayerSuffix().getString());
                if (line != null && line.contains("Anticheat")) {
                    return line.replace("\u00a7", "").trim();
                }
            }
            return "no anticheat line";
        });
    }

    /** Control: the same sprint on the longjump warp with every ring feature off and no rings at all. */
    private static String controlRun(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp longjump"));
        ctx.waitTicks(40);
        turnTo(ctx, 180f);
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.jumpRings = false;
            c.edgeRings = false;
            c.autoBonzo = false;
        });
        Run run = sprint(ctx, 60, at -> at[2] < start[2] - 12.0);
        double went = ctx.computeOnClient(mc -> Math.hypot(mc.player.getX() - start[0], mc.player.getZ() - start[2]));
        String result = String.format(Locale.ROOT, "%d jump(s), got %.1f blocks, %d setback(s)%s", run.jumps, went,
                run.setbacks, run.messages);
        log("   control (no rings): " + result);
        ctx.waitTicks(60);
        return result;
    }

    /** Longjump warp: face north, a jump ring 3 blocks ahead (radius 2), sprint 12 blocks. */
    private static String jumpRingRun(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp longjump"));
        ctx.waitTicks(40);
        turnTo(ctx, 180f);
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.rings.add(new dev.flawzer.addons.feature.JumpRings.Ring(start[0], start[1], start[2] - 3.0, 2.0));
            c.jumpRings = true;
            c.edgeRings = true;
            c.showRings = true;
        });
        Run run = sprint(ctx, 60, at -> at[2] < start[2] - 12.0);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.rings.clear());
        String result = String.format(Locale.ROOT, "%d jump(s), first %.1f blocks past the start (ring edge at 5.0), %d setback(s)%s",
                run.jumps, run.firstJumpAt, run.setbacks, run.messages);
        log("   jump ring: " + result);
        return result;
    }

    /**
     * Longjump warp, facing north: a long jump ring over the flat floor ahead (as long as the floor allows, up to 12
     * blocks), Re-jump delay 10, walked through without sprinting. Each landing inside it jumps you again, no sooner than
     * 10 ticks after the last jump.
     */
    private static String rejumpRun(ClientGameTestContext ctx) {
        // One command every few seconds on this server.
        ctx.waitTicks(100);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp longjump"));
        ctx.waitTicks(40);
        turnTo(ctx, 180f);
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        // Flat floor ahead: solid underfoot at the same level, two blocks of air above, for how many blocks north.
        int flat = ctx.computeOnClient(mc -> {
            net.minecraft.core.BlockPos feet = mc.player.blockPosition();
            int n = 0;
            for (int i = 1; i <= 14; i++) {
                net.minecraft.core.BlockPos at = feet.offset(0, 0, -i);
                if (solid(mc, at) || solid(mc, at.above()) || !solid(mc, at.below())) {
                    break;
                }
                n = i;
            }
            return n;
        });
        if (flat < 7) {
            log("   re-jump: only " + flat + " flat block(s) north of the longjump warp, skipped");
            return "skipped (only " + flat + " flat blocks ahead)";
        }
        double radius = Math.min(6.0, (flat - 2) / 2.0);
        double centre = start[2] - 1.0 - radius;
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.rings.add(new dev.flawzer.addons.feature.JumpRings.Ring(start[0], start[1], centre, radius));
            c.jumpRings = true;
            c.edgeRings = false;
            c.jumpRejumpDelay = 10;
            c.showRings = true;
        });
        Run run = move(ctx, false, 120, at -> at[2] < start[2] - flat + 0.5 || at[1] < start[1] - 1.0);
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.rings.clear();
            FlawzerConfig.INSTANCE.jumpRejumpDelay = 5;
        });
        int minGap = Integer.MAX_VALUE;
        for (int i = 1; i < run.jumpTicks.size(); i++) {
            minGap = Math.min(minGap, run.jumpTicks.get(i) - run.jumpTicks.get(i - 1));
        }
        String result = String.format(Locale.ROOT, "%d jump(s) in a %.0f-block ring (delay 10), ticks %s, fewest apart %s, %d setback(s)%s",
                run.jumps, radius * 2, run.jumpTicks, run.jumpTicks.size() > 1 ? String.valueOf(minGap) : "-", run.setbacks, run.messages);
        log("   re-jump: " + result);
        return result;
    }

    /**
     * Longjump warp, facing north: a square jump ring (radius 2) whose centre is 1.9 blocks to the side of the path and
     * 4 blocks ahead, so only a square reaches the path, from 2 blocks ahead. Sprint 10 blocks.
     */
    private static String squareRun(ClientGameTestContext ctx) {
        ctx.waitTicks(100);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp longjump"));
        ctx.waitTicks(40);
        turnTo(ctx, 180f);
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.rings.add(new dev.flawzer.addons.feature.JumpRings.Ring(start[0] + 1.9, start[1], start[2] - 4.0, 2.0));
            c.jumpRings = true;
            c.edgeRings = false;
            c.squareJumpRings = true;
            c.showRings = true;
        });
        Run run = sprint(ctx, 60, at -> at[2] < start[2] - 10.0);
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.rings.clear();
            FlawzerConfig.INSTANCE.squareJumpRings = false;
        });
        String result = String.format(Locale.ROOT, "%d jump(s), first %.1f blocks past the start (square side at 2.0;"
                + " a circle would only reach the path at 3.4-4.6), %d setback(s)%s", run.jumps, run.firstJumpAt,
                run.setbacks, run.messages);
        log("   square ring: " + result);
        return result;
    }

    /** fall-5 warp: the nearest ledge, a smooth turn to it, an edge ring where you stand, sprint off it. */
    private static String edgeRingRun(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("warp fall-5"));
        ctx.waitTicks(40);
        // The nearest edge with a drop of at least 2 blocks, in one of the four directions, within 12 blocks.
        double[] edge = ctx.computeOnClient(mc -> {
            int[][] steps = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};
            float[] yaws = {0f, 90f, 180f, 270f};
            net.minecraft.core.BlockPos feet = mc.player.blockPosition();
            double[] best = {-1, 99, 0};
            for (int d = 0; d < 4; d++) {
                for (int i = 1; i <= 12; i++) {
                    net.minecraft.core.BlockPos at = feet.offset(steps[d][0] * i, 0, steps[d][1] * i);
                    if (solid(mc, at) || solid(mc, at.above())) {
                        break;
                    }
                    if (!solid(mc, at.below()) && !solid(mc, at.below(2))) {
                        if (i < best[1]) {
                            best = new double[]{yaws[d], i, d};
                        }
                        break;
                    }
                }
            }
            return best;
        });
        if (edge[0] < 0) {
            log("   edge ring: no ledge within 12 blocks of the fall-5 warp");
            return "no ledge found at fall-5";
        }
        turnTo(ctx, (float) edge[0]);
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.rings.add(dev.flawzer.addons.feature.JumpRings.Ring.edge(start[0], start[1], start[2], 1.5));
            // Jump Rings off: edge rings are their own feature.
            c.jumpRings = false;
            c.edgeRings = true;
            c.edgeDistance = 0.0;
            c.showRings = true;
        });
        log(String.format(Locale.ROOT, "   ledge %d block(s) ahead, facing yaw %.0f", (int) edge[1], edge[0]));
        Run run = sprint(ctx, 80, at -> at[1] < start[1] - 3.0 && at[3] > 0);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.rings.clear());
        String result = String.format(Locale.ROOT, "%s, %d setback(s)%s",
                run.jumps > 0 ? "jumped at the ledge (" + run.jumps + " jump(s))" : "did NOT jump (walked off)", run.setbacks, run.messages);
        log("   edge ring: " + result);
        return result;
    }

    private record Run(int jumps, double firstJumpAt, int setbacks, String messages, List<Integer> jumpTicks) {
    }

    private static Run sprint(ClientGameTestContext ctx, int maxTicks, java.util.function.Predicate<double[]> done) {
        return move(ctx, true, maxTicks, -1, done);
    }

    private static Run move(ClientGameTestContext ctx, boolean sprinting, int maxTicks,
                            java.util.function.Predicate<double[]> done) {
        return move(ctx, sprinting, maxTicks, -1, done);
    }

    /**
     * Hold forward and sprint until {@code done} says so (given {x, y, z, onGround}) or {@code maxTicks} pass; count
     * the jumps (leaving the ground going up), the setbacks (the server moving you), and keep every server message.
     */
    /** As above; {@code jumpAt} at least 0: press jump (held one tick) once, that many blocks from the start. */
    private static Run move(ClientGameTestContext ctx, boolean sprinting, int maxTicks, double jumpAt,
                            java.util.function.Predicate<double[]> done) {
        chat.clear();
        boolean pressed = false;
        ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.start());
        double[] start = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        ctx.getInput().holdKey(o -> o.keyUp);
        if (sprinting) {
            ctx.getInput().holdKey(o -> o.keySprint);
        }
        List<Integer> jumpTicks = new java.util.ArrayList<>();
        int jumps = 0;
        double firstJumpAt = -1;
        boolean wasOnGround = true;
        for (int t = 0; t < maxTicks; t++) {
            ctx.waitTick();
            double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    mc.player.onGround() ? 1 : 0, mc.player.getDeltaMovement().y});
            boolean onGround = at[3] > 0;
            if (wasOnGround && !onGround && at[4] > 0) {
                jumps++;
                jumpTicks.add(t);
                if (firstJumpAt < 0) {
                    firstJumpAt = Math.hypot(at[0] - start[0], at[2] - start[2]);
                }
            }
            wasOnGround = onGround;
            if (done.test(at)) {
                break;
            }
            if (jumpAt >= 0 && !pressed && onGround && Math.hypot(at[0] - start[0], at[2] - start[2]) >= jumpAt) {
                // Held for one tick, the way a tap of the space bar is.
                ctx.getInput().holdKey(o -> o.keyJump);
                ctx.waitTick();
                ctx.getInput().releaseKey(o -> o.keyJump);
                pressed = true;
                double[] j = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        mc.player.onGround() ? 1 : 0, mc.player.getDeltaMovement().y});
                if (j[3] == 0 && j[4] > 0) {
                    jumps++;
                    jumpTicks.add(t + 1);
                    if (firstJumpAt < 0) {
                        firstJumpAt = Math.hypot(j[0] - start[0], j[2] - start[2]);
                    }
                }
                wasOnGround = j[3] > 0;
            }
        }
        if (sprinting) {
            ctx.getInput().releaseKey(o -> o.keySprint);
        }
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.waitTicks(30);
        ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.stop());
        int setbacks = dev.testkit.harness.PacketTrace.received("player_position");
        StringBuilder messages = new StringBuilder();
        for (String line : chat) {
            // Other players' chat is "[rank] name » text"; everything else is the server's.
            if (!line.contains("\u00bb") && !line.isBlank()) {
                messages.append("\n        server: ").append(line);
            }
        }
        return new Run(jumps, firstJumpAt, setbacks, messages.toString(), jumpTicks);
    }

    /** Turn to {@code yaw} over 10 ticks, eased, the way a mouse turn looks (no snap for an anticheat to judge). */
    private static void turnTo(ClientGameTestContext ctx, float yaw) {
        float from = ctx.computeOnClient(mc -> mc.player.getYRot());
        float delta = net.minecraft.util.Mth.wrapDegrees(yaw - from);
        float pitchFrom = ctx.computeOnClient(mc -> mc.player.getXRot());
        for (int i = 1; i <= 10; i++) {
            float t = i / 10f;
            float eased = t * t * (3f - 2f * t);
            ctx.runOnClient(mc -> {
                mc.player.setYRot(from + delta * eased);
                mc.player.setXRot(net.minecraft.util.Mth.lerp(eased, pitchFrom, 10f));
            });
            ctx.waitTick();
        }
        ctx.waitTicks(5);
    }

    /** The open screen: a menu's title and the items in its own slots (not your inventory), or what screen it is. */
    private static String describeScreen(net.minecraft.client.Minecraft mc) {
        if (mc.gui.screen() == null) {
            return "none";
        }
        if (!(mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> menu)) {
            return mc.gui.screen().getClass().getSimpleName() + " \"" + mc.gui.screen().getTitle().getString() + "\"";
        }
        StringBuilder out = new StringBuilder("menu \"" + ChatFormatting.stripFormatting(menu.getTitle().getString()) + "\":");
        for (var slot : menu.getMenu().slots) {
            if (slot.container == mc.player.getInventory() || !slot.hasItem()) {
                continue;
            }
            out.append("\n    slot ").append(slot.index).append(": ")
                    .append(ChatFormatting.stripFormatting(slot.getItem().getHoverName().getString()));
            var lore = slot.getItem().get(net.minecraft.core.component.DataComponents.LORE);
            if (lore != null && !lore.lines().isEmpty()) {
                out.append("  (").append(ChatFormatting.stripFormatting(lore.lines().get(0).getString())).append(")");
            }
        }
        return out.toString();
    }

    /** Attempts at joining before giving up, and the wait before each retry (ticks): 20 s, 40 s, 60 s. */
    private static final int ATTEMPTS = 4;
    private static final int[] RETRY_WAIT = {400, 800, 1200};

    /**
     * Join, and stay joined through the proxy's server switches, relogging when a join fails. Two failures seen so far:
     * Mojang's session server answering the login with an error (rate limited, 429, or "Service unavailable"), which
     * leaves the client on the Disconnected screen or stuck connecting; and a race in vanilla 26.1.2, which answers a
     * keep-alive on the network thread, so one that lands between "finish configuration" going out and the play
     * protocol being set up drops the client with "Pipeline has no outbound protocol configured". Every attempt and its
     * reason is logged; after {@value #ATTEMPTS} it gives up.
     */
    static void connect(ClientGameTestContext ctx) {
        // Never Hypixel: it is the user's real account, and they must be asked first. Only the test server is allowed.
        if (HOST.toLowerCase(Locale.ROOT).contains("hypixel")) {
            throw new AssertionError("[live] refusing to connect to " + HOST + ": never join Hypixel without asking the user");
        }
        for (int attempt = 1; ; attempt++) {
            Disconnects.clear();
            chat.clear();
            ctx.runOnClient(mc -> {
                ServerData data = new ServerData("live", HOST, ServerData.Type.OTHER);
                // Decline the server's resource pack ("No" on its prompt): no download, nothing over the screen.
                data.setResourcePackStatus(ServerData.ServerPackStatus.DISABLED);
                ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(HOST), data, false, null);
            });
            String failed = null;
            try {
                ctx.waitFor(mc -> (mc.player != null && mc.level != null) || Disconnects.last() != null
                        || mc.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen, 900);
            } catch (AssertionError timedOut) {
                failed = "no answer within 45 s";
            }
            // Through the proxy's hand-over to the server behind it, which reconfigures the connection again.
            for (int t = 0; failed == null && t < 100 && Disconnects.last() == null && !onDisconnectedScreen(ctx); t++) {
                ctx.waitTick();
            }
            if (failed == null && Disconnects.last() != null) {
                failed = Disconnects.last();
            }
            if (failed == null && onDisconnectedScreen(ctx)) {
                failed = ctx.computeOnClient(mc -> mc.gui.screen().getNarrationMessage().getString());
            }
            if (failed == null) {
                break;
            }
            log("attempt " + attempt + " failed: \"" + failed + "\""
                    + (failed.contains("Pipeline has no outbound protocol configured") ? " (vanilla keep-alive race)" : ""));
            // Cancel whatever is left of it, the way the Cancel button does, and go back to the title screen.
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof ConnectScreen connecting) {
                    connecting.onClose();
                }
            });
            ctx.setScreen(TitleScreen::new);
            if (attempt >= ATTEMPTS) {
                throw new AssertionError("[live] could not join " + HOST + " in " + ATTEMPTS + " attempts; last: \""
                        + failed + "\"");
            }
            int wait = RETRY_WAIT[Math.min(attempt - 1, RETRY_WAIT.length - 1)];
            log("relogging in " + wait / 20 + " s");
            ctx.waitTicks(wait);
        }
        log("connected to " + HOST + " as " + ctx.computeOnClient(mc -> mc.player.getGameProfile().name()));
    }

    private static boolean onDisconnectedScreen(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen);
    }

    static void disconnect(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (mc.level != null) {
                mc.disconnectWithProgressScreen();
            }
        });
        ctx.waitFor(mc -> mc.level == null, 600);
        ctx.waitTicks(20);
        ctx.setScreen(TitleScreen::new);
        ctx.waitTicks(10);
    }

    /** What the server shows: brand, game mode, position, hotbar, sidebar. */
    private static void report(ClientGameTestContext ctx) {
        log(ctx.computeOnClient(mc -> String.format(Locale.ROOT, "brand %s, game mode %s, at %.1f %.1f %.1f, on ground %s",
                mc.player.connection.serverBrand(), mc.gameMode.getPlayerMode(), mc.player.getX(), mc.player.getY(),
                mc.player.getZ(), mc.player.onGround())));
        log("hotbar: " + ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 9; i++) {
                var stack = mc.player.getInventory().getItem(i);
                if (!stack.isEmpty()) {
                    out.append(i).append('=').append(stack.getHoverName().getString()).append("  ");
                }
            }
            return out.isEmpty() ? "empty" : out.toString();
        }));
        log("sidebar: " + ctx.computeOnClient(mc -> {
            Objective objective = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
            if (objective == null) {
                return "none";
            }
            StringBuilder out = new StringBuilder(objective.getDisplayName().getString());
            for (PlayerScoreEntry entry : mc.level.getScoreboard().listPlayerScores(objective)) {
                PlayerTeam team = mc.level.getScoreboard().getPlayersTeam(entry.owner());
                String line = team == null ? entry.owner()
                        : team.getPlayerPrefix().getString() + entry.owner() + team.getPlayerSuffix().getString();
                out.append(" | ").append(ChatFormatting.stripFormatting(line));
            }
            return out.toString();
        }));
    }

    /**
     * The commands the server sent for tab completion (nothing is sent to read them): every top-level name, and the
     * sub-commands of any that look like they pick an anticheat, change settings or move you somewhere.
     */
    private static void commands(ClientGameTestContext ctx) {
        log("server commands: " + ctx.computeOnClient(mc -> {
            var root = mc.player.connection.getCommands().getRoot();
            java.util.List<String> names = new java.util.ArrayList<>();
            for (var child : root.getChildren()) {
                names.add(child.getName());
            }
            java.util.Collections.sort(names);
            return String.join(" ", names);
        }));
        String detail = ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (var child : mc.player.connection.getCommands().getRoot().getChildren()) {
                String name = child.getName().toLowerCase(Locale.ROOT);
                if (name.matches(".*(ac|anticheat|cheat|check|test|setting|spawn|warp|arena|mode|kit|gamemode|fly|speed|menu).*")) {
                    out.append("\n    /").append(child.getName());
                    for (var sub : child.getChildren()) {
                        out.append(" [").append(sub.getName());
                        java.util.List<String> subs = new java.util.ArrayList<>();
                        for (var subsub : sub.getChildren()) {
                            subs.add(subsub.getName());
                        }
                        if (!subs.isEmpty()) {
                            out.append(": ").append(String.join(" ", subs.subList(0, Math.min(subs.size(), 20))));
                        }
                        out.append("]");
                    }
                }
            }
            return out.toString();
        });
        log("commands that look relevant:" + (detail.isEmpty() ? " none" : detail));
    }

    /** Named entities within 40 blocks (NPCs, holograms): type, name and where. */
    private static void namedEntities(ClientGameTestContext ctx) {
        log("named entities within 40 blocks:" + ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (var e : mc.level.entitiesForRendering()) {
                if (e == mc.player || e.distanceTo(mc.player) > 40 || (!e.hasCustomName() && !(e instanceof net.minecraft.world.entity.player.Player))) {
                    continue;
                }
                out.append(String.format(Locale.ROOT, "\n    %s \"%s\" at %.1f %.1f %.1f", e.getType().toShortString(),
                        ChatFormatting.stripFormatting(e.getDisplayName().getString()), e.getX(), e.getY(), e.getZ()));
            }
            return out.isEmpty() ? " none" : out.toString();
        }));
    }

    private static void hookChat() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientReceiveMessageEvents.GAME.register((message, overlay) ->
                chat.add((overlay ? "[action bar] " : "") + ChatFormatting.stripFormatting(message.getString())));
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, receivedAt) ->
                chat.add("[chat] " + ChatFormatting.stripFormatting(message.getString())));
    }

    private static void log(String line) {
        System.out.println("[live] " + line);
    }
}
