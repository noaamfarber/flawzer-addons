package dev.testkit.gametest;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.FlawzerGui;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The dungeon features (kittycat 1.0.0 for 26.1.2), ZACA's star mob tracers and the Flawzer menu, played through in a
 * singleplayer world built like the real thing: the F7 gate lever and the six lights-device levers at their F7
 * coordinates, terminals named the way Hypixel names them, the five P5 cauldrons where they are, and a dungeon room on
 * Hypixel's 32-block grid with starred mobs tagged the way Hypixel tags them. Chat lines are Hypixel's own.
 *
 * <p>This is a <b>functional and visual</b> check, not an anticheat one: the integrated server has no anticheat, so
 * nothing here says whether Grim or Hypixel would flag these features. Each feature has to do its job (clicks counted
 * on the server as they arrive, tracer targets read from the mod) and leave alone what it should.
 *
 * <p>Run:  {@code ./gradlew runClientGameTest -Pscenario=flawzer-dungeon}
 */
public class FlawzerDungeonTests implements FabricClientGameTest {
    private static final String NAME = "90-flawzer-dungeon";

    private static final BlockPos GATE_LEVER = new BlockPos(106, 124, 113);
    /** Same kind of lever, not in kittycat's list: the triggerbot must leave it alone. */
    private static final BlockPos OTHER_LEVER = new BlockPos(104, 124, 113);
    /** The lights device, from kittycat's list. */
    private static final List<BlockPos> DEVICE_LEVERS = List.of(
            new BlockPos(62, 133, 142), new BlockPos(58, 133, 142), new BlockPos(60, 134, 142),
            new BlockPos(60, 135, 142), new BlockPos(62, 136, 142), new BlockPos(58, 136, 142));
    private static final BlockPos RED_CAULDRON = new BlockPos(51, 7, 42);
    private static final BlockPos ORANGE_CAULDRON = new BlockPos(57, 7, 42);
    /** The east edge of dungeon grid cell 2: x beyond this is the next room in the star mob test. */
    private static final double ROOM_EAST_EDGE = -105;

    /** Categories in the menu, in tab order (FlawzerGui shows one tab each). */
    private static final int CATEGORIES = 4;

    /** Interactions the server received, keyed by what was clicked. */
    private static final Map<String, AtomicInteger> serverClicks = new ConcurrentHashMap<>();
    private static boolean hooked;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        SuiteVerdict.expect(NAME);
        hookServer();
        int[] oldSize = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        ctx.getInput().resizeWindow(1600, 900);
        ctx.runOnClient(mc -> {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.bobView().set(false);
            allOff();
        });

        try (TestSingleplayerContext world = ctx.worldBuilder().setUseConsistentSettings(true).create()) {
            var s = world.getServer();
            s.runCommand("time set noon");
            // Creative: a teleport into a map that is not built yet lands in mid-air, and survival dies of the fall.
            s.runCommand("gamemode creative @a");
            arrive(ctx, world, 106.5, 124, 111.5, 0, 0);
            buildLeverRoom(world);
            arrive(ctx, world, 106.5, 124, 111.5, 0, 0);
            check(isBlock(world, GATE_LEVER, Blocks.LEVER) && isBlock(world, OTHER_LEVER, Blocks.LEVER),
                    "premise: the two levers were not placed");
            String where = ctx.computeOnClient(mc -> mc.player.isAlive() + " " + mc.screen + " "
                    + mc.player.blockPosition().toShortString());
            check(where.equals("true null 106, 124, 111"), "premise: player alive, no screen, on the platform; got " + where);

            menuScreenshots(ctx);
            gateLever(ctx, world);
            deviceLevers(ctx, world);
            terminals(ctx, world);
            relics(ctx, world);
            starMobTracers(ctx, world);
            SuiteVerdict.finished(NAME);
        } finally {
            ctx.runOnClient(mc -> allOff());
            ctx.getInput().resizeWindow(oldSize[0], oldSize[1]);
        }
    }

    // ------------------------------------------------------------------------------------------------ menu

    private void menuScreenshots(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.leverTriggerbot = true;
            c.leverForGate = true;
            c.relics = true;
            c.cauldronTriggerbot = true;
            c.terminals = true;
            c.terminalShowHitbox = true;
            c.starMobHighlighter = true;
            c.starTracer = true;
            c.starTracerAt = 3;
            c.starHealthColors = true;
        });
        ctx.setScreen(() -> new FlawzerGui(null));
        ctx.waitTicks(10);
        int scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int guiW = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int guiH = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        // FlawzerGui's layout: the window centred, category tabs right-aligned in its header, feature rows on the
        // left from y + 46, 42 apart.
        int w = Math.min(guiW - 24, 470);
        int h = Math.min(guiH - 24, 290);
        int x = (guiW - w) / 2;
        int y = (guiH - h) / 2;
        int tabW = Math.min(70, (w - 176) / CATEGORIES - 4);
        int tabsX = x + w - 34 - CATEGORIES * (tabW + 4) + 4;
        log("gui scale " + scale + ", gui " + guiW + "x" + guiH + ", window at " + x + "," + y + " size " + w + "x" + h);

        String[][] shots = {
            {"0", "0", "flawzer-gui-1-lever"},
            {"0", "1", "flawzer-gui-2-relics"},
            {"0", "2", "flawzer-gui-3-terminals"},
            {"1", "2", "flawzer-gui-4-movement"},
            {"2", "0", "flawzer-gui-5-visuals"},
        };
        for (String[] shot : shots) {
            int tab = Integer.parseInt(shot[0]);
            int row = Integer.parseInt(shot[1]);
            click(ctx, scale, tabsX + tab * (tabW + 4) + tabW / 2.0, y + 22);
            click(ctx, scale, x + 10 + 60, y + 46 + row * 42 + 19);
            ctx.getInput().setCursorPos(10, 10);
            ctx.waitTicks(10);
            log("screenshot " + ctx.takeScreenshot(shot[2]));
        }

        ctx.setScreen(() -> null);
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> allOff());
    }

    private static void click(ClientGameTestContext ctx, int scale, double guiX, double guiY) {
        ctx.getInput().setCursorPos(guiX * scale, guiY * scale);
        ctx.waitTick();
        ctx.getInput().pressMouse(0);
        ctx.waitTicks(2);
    }

    // ------------------------------------------------------------------------------------- lever triggerbot

    private static void buildLeverRoom(TestSingleplayerContext world) {
        var s = world.getServer();
        s.runCommand("fill 100 123 105 112 123 117 minecraft:stone");
        s.runCommand("fill 100 124 105 112 128 117 minecraft:air");
        s.runCommand("setblock 106 124 114 minecraft:stone");
        s.runCommand("setblock 104 124 114 minecraft:stone");
        s.runCommand("setblock 106 124 113 minecraft:lever[face=wall,facing=north,powered=false]");
        s.runCommand("setblock 104 124 113 minecraft:lever[face=wall,facing=north,powered=false]");
    }

    private void gateLever(ClientGameTestContext ctx, TestSingleplayerContext world) {
        // Control 1: feature off, looking at the gate lever: nothing happens.
        look(ctx, leverFace(GATE_LEVER));
        ctx.waitTicks(10);
        check(!powered(world, GATE_LEVER), "gate lever flipped with the triggerbot off");
        check(crosshairOn(ctx, GATE_LEVER), "premise: crosshair is not on the gate lever");

        // Control 2: feature on, looking at a lever that is not an F7 lever: nothing happens.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.leverTriggerbot = true;
            FlawzerConfig.INSTANCE.leverForGate = true;
        });
        look(ctx, leverFace(OTHER_LEVER));
        ctx.waitTicks(10);
        check(!powered(world, OTHER_LEVER), "a lever outside kittycat's list was flipped");

        // The real thing: looking at the F7 gate lever flips it within a few ticks, and only once in the cooldown.
        look(ctx, leverFace(GATE_LEVER));
        int waited = waitForPowered(ctx, world, GATE_LEVER, 20);
        check(waited >= 0, "gate lever not flipped within 20 ticks with the triggerbot on");
        ctx.waitTicks(10);
        check(powered(world, GATE_LEVER), "gate lever was flipped back inside the cooldown");
        log("gate lever: flipped " + waited + " tick(s) after the crosshair landed; the non-F7 lever stayed off");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.leverTriggerbot = false);
    }

    /** The lights device: six levers on one wall, flipped one after another from where a player stands for it. */
    private void deviceLevers(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 60.5, 133, 139.5, 0, 0);
        s.runCommand("fill 55 132 136 65 132 141 minecraft:stone");
        s.runCommand("fill 55 133 136 65 138 141 minecraft:air");
        s.runCommand("fill 55 132 143 65 138 143 minecraft:stone");
        s.runCommand("fill 55 133 142 65 138 142 minecraft:air");
        for (BlockPos lever : DEVICE_LEVERS) {
            s.runCommand("setblock " + lever.getX() + " " + lever.getY() + " " + lever.getZ()
                    + " minecraft:lever[face=wall,facing=north,powered=false]");
        }
        arrive(ctx, world, 60.5, 133, 139.5, 0, 0);
        for (BlockPos lever : DEVICE_LEVERS) {
            check(isBlock(world, lever, Blocks.LEVER), "premise: device lever " + lever.toShortString() + " not placed");
        }

        // Gate levers only: the device levers are not touched.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.leverTriggerbot = true;
            FlawzerConfig.INSTANCE.leverForGate = true;
            FlawzerConfig.INSTANCE.leverForDevice = false;
        });
        look(ctx, leverFace(DEVICE_LEVERS.get(0)));
        ctx.waitTicks(10);
        check(!powered(world, DEVICE_LEVERS.get(0)), "a device lever was flipped with only 'For gate levers' on");

        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.leverForDevice = true);
        StringBuilder ticks = new StringBuilder();
        for (BlockPos lever : DEVICE_LEVERS) {
            look(ctx, leverFace(lever));
            check(crosshairOn(ctx, lever), "premise: crosshair is not on device lever " + lever.toShortString());
            int waited = waitForPowered(ctx, world, lever, 10);
            check(waited >= 0, "device lever " + lever.toShortString() + " not flipped within 10 ticks");
            ticks.append(' ').append(waited);
        }
        log("device levers: all 6 flipped in turn, ticks after the crosshair landed:" + ticks);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.leverTriggerbot = false);
    }

    private static Vec3 leverFace(BlockPos lever) {
        // Wall levers facing north sit against the south side of their block.
        return Vec3.atCenterOf(lever).add(0, 0, 0.3);
    }

    private static int waitForPowered(ClientGameTestContext ctx, TestSingleplayerContext world, BlockPos pos, int maxTicks) {
        for (int t = 0; t <= maxTicks; t++) {
            if (powered(world, pos)) {
                return t;
            }
            ctx.waitTick();
        }
        return -1;
    }

    private static boolean powered(TestSingleplayerContext world, BlockPos pos) {
        return world.getServer().computeOnServer(server ->
                server.overworld().getBlockState(pos).getValue(BlockStateProperties.POWERED));
    }

    // ------------------------------------------------------------------------------------------- terminals

    /**
     * Two terminals named the two ways Hypixel names them. The triggerbot opens the one under the crosshair once, the
     * other once, the first again after looking away: it remembers only the last terminal's x/z.
     */
    private void terminals(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 106.5, 124, 111.5, -90, 0);
        s.runCommand("summon minecraft:armor_stand 108.5 124 111.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        s.runCommand("summon minecraft:armor_stand 108.5 124 109.5 {CustomName:\"CLICK HERE\",CustomNameVisible:1b,NoGravity:1b}");
        // Two more ahead of the player but out of the 3-block crosshair ray: these draw red.
        s.runCommand("summon minecraft:armor_stand 111.5 124 108.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        s.runCommand("summon minecraft:armor_stand 111.5 124 114.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        // A pillar in front of the right-hand one: the boxes are depth-tested, so it hides part of that box.
        s.runCommand("fill 110 124 113 110 124 113 minecraft:stone");
        ctx.waitTicks(5);
        int stands = ctx.computeOnClient(mc -> {
            int n = 0;
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof ArmorStand && List.of("Inactive Terminal", "CLICK HERE").contains(e.getName().getString())) {
                    n++;
                }
            }
            return n;
        });
        check(stands == 4, "premise: expected 4 terminal stands on the client, saw " + stands);

        Vec3 first = new Vec3(108.5, 125.0, 111.5);
        Vec3 second = new Vec3(108.5, 125.0, 109.5);
        look(ctx, first);
        ctx.waitTicks(10);
        check(clicks("terminal") == 0, "terminal clicked with the triggerbot off");

        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = true;
            FlawzerConfig.INSTANCE.terminalTriggerbot = true;
            FlawzerConfig.INSTANCE.terminalShowHitbox = true;
        });
        ctx.waitTicks(20);
        int a = clicks("terminal");
        look(ctx, second);
        check("CLICK HERE".equals(crosshairEntity(ctx)), "premise: crosshair is not on the CLICK HERE terminal");
        ctx.waitTicks(20);
        int b = clicks("terminal");
        look(ctx, first);
        ctx.waitTicks(20);
        int c = clicks("terminal");
        log("terminal triggerbot: " + a + " click(s) on the first, " + (b - a) + " on CLICK HERE, "
                + (c - b) + " back on the first (20 ticks each)");
        check(a == 1 && b - a == 1 && c - b == 1, "expected 1 click per terminal change, got " + a + "/" + (b - a) + "/" + (c - b));

        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-6-terminal-hitboxes"));
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = false;
            FlawzerConfig.INSTANCE.terminalTriggerbot = false;
            FlawzerConfig.INSTANCE.terminalShowHitbox = false;
        });
        s.runCommand("kill @e[type=minecraft:armor_stand]");
    }

    // --------------------------------------------------------------------------------------------- relics

    /**
     * The P5 cauldrons where they are, holding the red relic. The triggerbot waits for Hypixel's pick-up line, ignores
     * the orange cauldron, and places on the red one exactly once. Then Necron's last line turns the spawn boxes on.
     */
    private void relics(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 54.5, 30, 45.5, 180, 30);
        s.runCommand("fill 44 6 37 64 6 49 minecraft:stone");
        s.runCommand("fill 44 7 37 64 11 49 minecraft:air");
        for (String c : new String[]{"49 7 44", "54 7 41", "59 7 44", "57 7 42", "51 7 42"}) {
            s.runCommand("setblock " + c + " minecraft:cauldron");
        }
        arrive(ctx, world, 54.5, 7, 45.5, 180, 30);
        s.runCommand("item replace entity @p weapon.mainhand with minecraft:player_head[custom_name=\"Corrupted Red Relic\"]");
        ctx.waitTicks(5);
        String held = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getHoverName().getString());
        check(isBlock(world, RED_CAULDRON, Blocks.CAULDRON) && isBlock(world, ORANGE_CAULDRON, Blocks.CAULDRON)
                && held.equals("Corrupted Red Relic"), "premise: cauldrons placed and holding the red relic; holding '" + held + "'");

        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.relics = true;
            FlawzerConfig.INSTANCE.cauldronTriggerbot = true;
        });
        look(ctx, Vec3.atCenterOf(RED_CAULDRON));
        check(crosshairOn(ctx, RED_CAULDRON), "premise: crosshair is not on the red cauldron");
        ctx.waitTicks(10);
        check(clicks("cauldron-red") == 0, "triggerbot fired before the relic was picked");

        String name = ctx.computeOnClient(mc -> mc.player.getName().getString());
        look(ctx, Vec3.atCenterOf(ORANGE_CAULDRON));
        check(crosshairOn(ctx, ORANGE_CAULDRON), "premise: crosshair is not on the orange cauldron");
        s.runCommand("tellraw @a \"" + name + " picked the Corrupted Red Relic!\"");
        ctx.waitTicks(15);
        check(clicks("cauldron-orange") == 0, "triggerbot placed the red relic on the orange cauldron");

        look(ctx, Vec3.atCenterOf(RED_CAULDRON));
        ctx.waitTicks(15);
        int placed = clicks("cauldron-red");
        log("cauldron triggerbot: 0 on the orange cauldron, " + placed + " on the red one after the pick-up line");
        check(placed == 1, "expected exactly 1 click on the red cauldron, got " + placed);

        // Spawn boxes: nothing until Necron's last line, then the five spots (the red one in reach here).
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.relicRenderSpawnBox = true);
        arrive(ctx, world, 21.5, 30, 62.5, 180, 30);
        s.runCommand("fill 16 5 55 26 5 66 minecraft:stone");
        s.runCommand("fill 16 6 55 26 10 66 minecraft:air");
        arrive(ctx, world, 21.0, 6, 61.6, 180, 45);
        s.runCommand("tellraw @a \"[BOSS] Necron: All this, for nothing...\"");
        ctx.runOnClient(mc -> mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(21.0, 6.81, 60.0)));
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-7-relic-spawn-box"));
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.relics = false);
    }

    // ------------------------------------------------------------------------------------- star mob tracers

    /**
     * A dungeon room on Hypixel's grid (cell 2,2: x and z from -136 to -106), the SKYBLOCK sidebar, Mort's opening line,
     * and four starred mobs in the room tagged "✯ Name current/max❤". One more starred mob stands in the next cell over,
     * across an empty gap, so it is another room; one unstarred mob is in this room. With "Tracer when left" at 3: no
     * tracers with four left, tracers to exactly this room's three after one dies.
     */
    private void starMobTracers(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, -121.5, 101, -121.5, 0, 0);
        s.runCommand("fill -136 100 -136 -106 100 -106 minecraft:polished_andesite");
        s.runCommand("fill -136 101 -136 -106 106 -106 minecraft:air");
        s.runCommand("fill -104 100 -136 -74 100 -106 minecraft:polished_andesite");
        s.runCommand("fill -104 101 -136 -74 106 -106 minecraft:air");
        arrive(ctx, world, -121.5, 101, -110.5, 180, 15);

        String[][] mobs = {
            // tag, x, z, health
            {"m1", "-127.5", "-125.5", "1M/1M"},
            {"m2", "-121.5", "-131.5", "500k/1M"},
            {"m3", "-115.5", "-126.5", "150k/1M"},
            {"m4", "-110.5", "-131.5", "900k/1M"},
            {"far", "-95.5", "-121.5", "1M/1M"},
        };
        for (String[] m : mobs) {
            spawnStarred(s, m[0], m[1], m[2], "✯ Zombie Commander " + m[3] + "❤");
        }
        // Not starred: a normal mob's tag has no star.
        s.runCommand("summon minecraft:husk -130.5 101 -114.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"plain\"]}");
        s.runCommand("summon minecraft:armor_stand -130.5 103.2 -114.5 {CustomName:\"Zombie 100❤\",CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b}");
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.starMobHighlighter = true;
            c.starTracer = true;
            c.starTracerAt = 3;
            c.starHealthColors = true;
            c.starDepthCheck = false;
        });
        ctx.waitTicks(10);
        check(tracerCount(ctx) == 0, "tracers before SkyBlock and a dungeon run");

        // On SkyBlock, in a run.
        s.runCommand("scoreboard objectives add sb dummy \"SKYBLOCK\"");
        s.runCommand("scoreboard objectives setdisplay sidebar sb");
        s.runCommand("tellraw @a \"[NPC] Mort: Here, I found this map when I first entered the dungeon.\"");
        ctx.waitTicks(10);
        int four = tracerCount(ctx);
        check(four == 0, "tracers with 4 starred mobs left in the room (tracer when left = 3): " + four);

        s.runCommand("kill @e[tag=m4]");
        s.runCommand("kill @e[tag=m4s]");
        ctx.waitTicks(10);
        int three = tracerCount(ctx);
        boolean farIncluded = ctx.computeOnClient(mc -> {
            for (int id : targetIds()) {
                Entity e = mc.level.getEntity(id);
                if (e != null && e.getX() > ROOM_EAST_EDGE) {
                    return true;
                }
            }
            return false;
        });
        log("star mob tracers: 0 with 4 left in the room, " + three + " with 3 left; the mob in the next room "
                + (farIncluded ? "was" : "was not") + " traced");
        check(three == 3 && !farIncluded, "expected tracers to exactly this room's 3 starred mobs, got " + three
                + (farIncluded ? " including the next room's" : ""));
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-8-star-tracers"));

        // The clear is over once the boss starts: blood cleared, then a boss line.
        s.runCommand("tellraw @a \"[BOSS] The Watcher: You have proven yourself. You may pass.\"");
        s.runCommand("tellraw @a \"[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!\"");
        ctx.waitTicks(10);
        int boss = tracerCount(ctx);
        log("star mob tracers after the boss started: " + boss);
        check(boss == 0, "tracers still drawn in the boss: " + boss);
        s.runCommand("scoreboard objectives remove sb");
    }

    private static void spawnStarred(TestServerContext s, String tag, String x, String z, String name) {
        s.runCommand("summon minecraft:husk " + x + " 101 " + z + " {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"" + tag + "\"]}");
        s.runCommand("summon minecraft:armor_stand " + x + " 103.2 " + z + " {CustomName:\"" + name
                + "\",CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b,Tags:[\"" + tag + "s\"]}");
    }

    /** How many mobs the highlighter is drawing tracers to right now. */
    private static int tracerCount(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> targetIds().size());
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> targetIds() {
        try {
            Field f = Class.forName("dev.flawzer.addons.feature.visuals.StarMobHighlighter").getDeclaredField("tracerTargets");
            f.setAccessible(true);
            return ((Map<Integer, Integer>) f.get(null)).keySet();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not read StarMobHighlighter.tracerTargets", e);
        }
    }

    // -------------------------------------------------------------------------------------------- helpers

    private static void hookServer() {
        if (hooked) {
            return;
        }
        hooked = true;
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer && entity instanceof ArmorStand) {
                serverClicks.computeIfAbsent("terminal", k -> new AtomicInteger()).incrementAndGet();
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (player instanceof ServerPlayer && hit.getBlockPos().equals(RED_CAULDRON)) {
                serverClicks.computeIfAbsent("cauldron-red", k -> new AtomicInteger()).incrementAndGet();
            }
            if (player instanceof ServerPlayer && hit.getBlockPos().equals(ORANGE_CAULDRON)) {
                serverClicks.computeIfAbsent("cauldron-orange", k -> new AtomicInteger()).incrementAndGet();
            }
            return InteractionResult.PASS;
        });
    }

    private static int clicks(String key) {
        AtomicInteger n = serverClicks.get(key);
        return n == null ? 0 : n.get();
    }

    /** Teleport, wait for the chunks: /fill and /setblock skip chunks that are not loaded. */
    private static void arrive(ClientGameTestContext ctx, TestSingleplayerContext world, double x, double y, double z,
                               float yaw, float pitch) {
        world.getServer().runCommand(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f %.1f %.1f", x, y, z, yaw, pitch));
        ctx.waitTicks(5);
        world.getClientLevel().waitForChunksRender();
    }

    private static boolean isBlock(TestSingleplayerContext world, BlockPos pos, Block block) {
        return world.getServer().computeOnServer(server -> server.overworld().getBlockState(pos).is(block));
    }

    private static boolean crosshairOn(ClientGameTestContext ctx, BlockPos pos) {
        return ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b && b.getBlockPos().equals(pos));
    }

    private static String crosshairEntity(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult e ? e.getEntity().getName().getString() : null);
    }

    private static void look(ClientGameTestContext ctx, Vec3 target) {
        ctx.runOnClient(mc -> mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, target));
        ctx.waitTicks(2);
    }

    private static void allOff() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.leverTriggerbot = c.leverForGate = c.leverForDevice = false;
        c.relics = c.cauldronTriggerbot = c.relicRenderSpawnBox = false;
        c.terminals = c.terminalTriggerbot = c.terminalShowHitbox = false;
        c.starMobHighlighter = false;
        FlawzerConfig.save();
        Minecraft.getInstance().options.keyUp.setDown(false);
    }

    private static void check(boolean ok, String failure) {
        if (!ok) {
            throw new AssertionError("[" + NAME + "] " + failure);
        }
    }

    private static void log(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
