package dev.testkit.gametest;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.feature.dungeons.Terminals;
import dev.flawzer.addons.gui.FlawzerGui;
import dev.testkit.harness.PacketTrace;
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
import net.minecraft.server.level.ParticleStatus;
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

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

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
            rings(ctx, world);
            relics(ctx, world);
            starMobTracers(ctx, world);
            dungeonBreaker(ctx, world);
            superboom(ctx, world);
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
            c.jumpRings = true;
            c.autoBonzo = true;
            c.bonzoRings = true;
            c.showRings = true;
            c.jumpRingColor = 0x55FFFF;
            c.bonzoRingColor = 0xFFAA00;
            c.edgeRingColor = 0x55FF55;
            c.collapsedFeatures.clear();
            c.starMobHighlighter = true;
            c.starTracer = true;
            c.starTracerAt = 3;
            c.starHealthColors = true;
            c.starTracerWidth = 2f;
            c.starTracerColor = 0xFFAA00;
        });
        ctx.setScreen(() -> new FlawzerGui(null));
        ctx.waitTicks(10);
        int scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int guiW = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int guiH = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        int[] win = FlawzerGui.window(guiW, guiH);
        int x = win[0];
        int y = win[1];
        int w = win[2];
        int h = win[3];
        log("gui scale " + scale + ", gui " + guiW + "x" + guiH + ", window at " + x + "," + y + " size " + w + "x" + h);

        // Category, whether to scroll the cards to the bottom, screenshot name.
        String[][] shots = {
            {"0", "top", "flawzer-gui-1-dungeons"},
            {"0", "bottom", "flawzer-gui-2-dungeons-more"},
            {"1", "top", "flawzer-gui-3-p3"},
            {"1", "bottom", "flawzer-gui-4-p3-ring-colours"},
            {"2", "top", "flawzer-gui-5-visuals"},
        };
        for (String[] shot : shots) {
            int category = Integer.parseInt(shot[0]);
            clickCategory(ctx, scale, x, y, category);
            if (shot[1].equals("bottom")) {
                scrollToBottom(ctx, scale, x, y, w, h);
            }
            ctx.getInput().setCursorPos(10, 10);
            ctx.waitTicks(10);
            log("screenshot " + ctx.takeScreenshot(shot[2]));
        }
        // The P3 category is called P3 and holds Jump Rings, Auto Bonzo (with its bonzo rings) and Show Rings.
        String p3 = ctx.computeOnClient(mc -> mc.screen instanceof FlawzerGui ? "open" : "closed");
        check(p3.equals("open"), "the menu closed while clicking through it");
        ringColoursInMenu(ctx, scale, x, y, w, h);
        tracerStyleInMenu(ctx, scale, x, y, w, h);
        foldInMenu(ctx, scale, x, y, w, h);

        ctx.setScreen(() -> null);
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> allOff());
    }

    private static void clickCategory(ClientGameTestContext ctx, int scale, int x, int y, int category) {
        click(ctx, scale, x + 40, FlawzerGui.categoryY(y, category) + FlawzerGui.CAT_H / 2.0);
    }

    /** Scrolls the cards to the bottom: the last card then ends CONTENT_END above the view's bottom. */
    private static void scrollToBottom(ClientGameTestContext ctx, int scale, int x, int y, int w, int h) {
        ctx.getInput().setCursorPos((x + w - 60) * scale, (y + h / 2.0) * scale);
        ctx.getInput().scroll(-40);
        ctx.waitTicks(20);
    }

    /** Bottom of the last option of the last card, with the cards scrolled to the bottom. */
    private static int lastOptionBottom(int y, int h) {
        return y + h - FlawzerGui.CONTENT_BOTTOM - FlawzerGui.CONTENT_END - FlawzerGui.CARD_BOTTOM;
    }

    /** Option rows run from the card's inner edge: {left of the bars, right of the bars}. */
    private static int[] barsX(int x, int w) {
        int cardLeft = x + FlawzerGui.SIDEBAR_W + FlawzerGui.CONTENT_PAD;
        int cardRight = x + w - FlawzerGui.CONTENT_PAD;
        return new int[]{cardLeft + FlawzerGui.CARD_PAD, cardRight - FlawzerGui.CARD_PAD};
    }

    /**
     * P3 > Show Rings, the last card, scrolled to the bottom: Bonzo ring colour is its last option, Edge ring colour
     * above it, Jump ring colour above that. Picks pink for jump rings and green for bonzo rings, each checked in the
     * config.
     */
    private void ringColoursInMenu(ClientGameTestContext ctx, int scale, int x, int y, int w, int h) {
        clickCategory(ctx, scale, x, y, 1);
        scrollToBottom(ctx, scale, x, y, w, h);
        // The pickers are folded: swatch and presets only.
        int bonzoTop = lastOptionBottom(y, h) - FlawzerGui.COLOR_H_FOLDED;
        int jumpTop = bonzoTop - 2 * FlawzerGui.COLOR_H_FOLDED;
        int tx1 = barsX(x, w)[0];
        double presetY = FlawzerGui.PRESET_Y_FOLDED + FlawzerGui.PRESET_SIZE / 2.0;
        click(ctx, scale, tx1 + 6 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0, jumpTop + presetY);
        click(ctx, scale, tx1 + 3 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0, bonzoTop + presetY);
        int[] picked = ctx.computeOnClient(mc -> new int[]{FlawzerConfig.INSTANCE.jumpRingColor, FlawzerConfig.INSTANCE.bonzoRingColor});
        log(String.format(Locale.ROOT, "ring colours in the menu: jump #%06X, bonzo #%06X", picked[0], picked[1]));
        check(picked[0] == 0xFF55FF && picked[1] == 0x55FF55,
                String.format(Locale.ROOT, "ring colour presets gave jump #%06X, bonzo #%06X", picked[0], picked[1]));
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-6-ring-colours-picked"));
    }

    /**
     * Visuals > Star Mob Highlighter, the only card, scrolled to the bottom: Depth check and Health colours (32 each)
     * end it, above them Tracer colour, above that Tracer width. Picks the pink preset, drags the hue a third of the
     * way (green), the shade to the middle (full green), and the width to 8, each checked in the config.
     */
    private void tracerStyleInMenu(ClientGameTestContext ctx, int scale, int x, int y, int w, int h) {
        clickCategory(ctx, scale, x, y, 2);
        scrollToBottom(ctx, scale, x, y, w, h);
        int colourTop = lastOptionBottom(y, h) - 2 * FlawzerGui.TOGGLE_H - FlawzerGui.COLOR_H_FOLDED;
        int widthTop = colourTop - FlawzerGui.SLIDER_H;
        int tx1 = barsX(x, w)[0];
        int tx2 = barsX(x, w)[1];

        click(ctx, scale, tx1 + 6 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0,
                colourTop + FlawzerGui.PRESET_Y_FOLDED + FlawzerGui.PRESET_SIZE / 2.0);
        int pink = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerColor);
        // Open the hue and shade bars by clicking the swatch (folded by default). The picker's top stays where it is.
        click(ctx, scale, tx2 - 11, colourTop + 10);
        click(ctx, scale, tx1 + (tx2 - tx1) / 3.0, colourTop + 34);
        int hueGreen = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerColor);
        click(ctx, scale, tx1 + (tx2 - tx1) / 2.0, colourTop + 46);
        int fullGreen = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerColor);
        click(ctx, scale, tx1 + (tx2 - tx1) * 7.0 / 9.0, widthTop + 32);
        float width = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerWidth);
        log(String.format(Locale.ROOT, "tracer style in the menu: preset #%06X, hue a third -> #%06X, shade middle -> #%06X,"
                + " width -> %.1f", pink, hueGreen, fullGreen, width));
        check(pink == 0xFF55FF, String.format(Locale.ROOT, "pink preset gave #%06X", pink));
        check(channel(hueGreen, 8) == 255 && channel(hueGreen, 16) < 0x70 && channel(hueGreen, 0) < 0x70,
                String.format(Locale.ROOT, "hue at a third should keep the tint and turn green, got #%06X", hueGreen));
        // One GUI pixel is about 1/350 of the bar, so a click can land a pixel off the middle: green 0xFE, not 0xFF.
        check(channel(fullGreen, 8) >= 0xF8 && channel(fullGreen, 16) < 30 && channel(fullGreen, 0) < 30,
                String.format(Locale.ROOT, "shade in the middle should be the full hue, got #%06X", fullGreen));
        check(width == 8f, "width slider at 7/9 should give 8, got " + width);

        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-7-tracer-style"));
    }

    /**
     * Right-click folds a card and right-click again unfolds it: Visuals > Star Mob Highlighter, the only card there,
     * scrolled back to the top. Folded, its options are gone and the cards no longer scroll.
     */
    private void foldInMenu(ClientGameTestContext ctx, int scale, int x, int y, int w, int h) {
        clickCategory(ctx, scale, x, y, 0);
        clickCategory(ctx, scale, x, y, 2);
        double cardX = x + FlawzerGui.SIDEBAR_W + FlawzerGui.CONTENT_PAD + 40;
        double headerY = y + FlawzerGui.PANE_HEADER_H + FlawzerGui.CONTENT_TOP + 12;
        rightClick(ctx, scale, cardX, headerY);
        boolean folded = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.collapsedFeatures.contains("Star Mob Highlighter"));
        boolean stillOn = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starMobHighlighter);
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-8-card-folded"));
        rightClick(ctx, scale, cardX, headerY);
        boolean unfolded = ctx.computeOnClient(mc -> !FlawzerConfig.INSTANCE.collapsedFeatures.contains("Star Mob Highlighter"));
        log("right-click fold: folded " + folded + ", feature still on " + stillOn + ", unfolded again " + unfolded);
        check(folded && unfolded, "right-click did not fold and unfold the card (folded " + folded + ", unfolded " + unfolded + ")");
        check(stillOn, "right-clicking the card switched the feature off");
    }

    private static void rightClick(ClientGameTestContext ctx, int scale, double guiX, double guiY) {
        ctx.getInput().setCursorPos(guiX * scale, guiY * scale);
        ctx.waitTick();
        ctx.getInput().pressMouse(1);
        ctx.waitTicks(2);
    }

    private static int channel(int rgb, int shift) {
        return rgb >> shift & 0xFF;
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
        frame(ctx, "sim-10-gate-lever-look");
        int waited = waitForPowered(ctx, world, GATE_LEVER, 20);
        frame(ctx, "sim-11-gate-lever-flipped");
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
        look(ctx, new Vec3(60.5, 134.5, 142.5));
        frame(ctx, "sim-20-device-levers-all-flipped");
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
     * Terminals as Hypixel builds them: an "Inactive Terminal" stand and a "CLICK HERE" stand at one spot. Two such
     * terminals in reach, two single stands out of it. One box per terminal (four, from six stands). The triggerbot is
     * kittycat's: it clicks what vanilla's crosshair is on, once per terminal x/z, so: one click while you keep looking;
     * one on the other terminal, one back on the first; none for the same terminal again after only looking away; none
     * through a mob standing in front of a terminal.
     */
    private void terminals(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 106.5, 124, 111.5, -90, 0);
        stackedTerminal(s, 108.5, 111.5);
        stackedTerminal(s, 108.5, 109.5);
        // Two more ahead of the player but out of the 3-block reach: these draw red.
        s.runCommand("summon minecraft:armor_stand 111.5 124 108.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        s.runCommand("summon minecraft:armor_stand 111.5 124 114.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        // A pillar in front of the right-hand one: the boxes are depth-tested, so it hides part of that box.
        s.runCommand("fill 110 124 113 110 124 113 minecraft:stone");
        ctx.waitTicks(5);
        int[] counts = ctx.computeOnClient(mc -> {
            int n = 0;
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof ArmorStand && List.of("Inactive Terminal", "CLICK HERE").contains(e.getName().getString())) {
                    n++;
                }
            }
            return new int[]{n, Terminals.terminals(mc.level).size()};
        });
        log("terminals: " + counts[0] + " stands make " + counts[1] + " terminals (one box each)");
        check(counts[0] == 6, "premise: expected 6 terminal stands on the client, saw " + counts[0]);
        check(counts[1] == 4, "expected the 6 stands to make 4 terminals, got " + counts[1]);

        Vec3 first = new Vec3(108.5, 125.0, 111.5);
        Vec3 second = new Vec3(108.5, 125.0, 109.5);
        Vec3 away = new Vec3(106.5, 124.0, 116.5);
        look(ctx, first);
        ctx.waitTicks(10);
        check(clicks("terminal") == 0, "terminal clicked with the triggerbot off");

        // Show Hitbox alone, the crosshair on a terminal: drawing the boxes must not click it.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = true;
            FlawzerConfig.INSTANCE.terminalTriggerbot = false;
            FlawzerConfig.INSTANCE.terminalShowHitbox = true;
        });
        visualsOnly(ctx, "terminal boxes, crosshair on a terminal, triggerbot off", 40);
        check(clicks("terminal") == 0, "a terminal was clicked while only its box was drawn");

        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = true;
            FlawzerConfig.INSTANCE.terminalTriggerbot = true;
            FlawzerConfig.INSTANCE.terminalShowHitbox = true;
        });
        // Already looking at it: how many ticks until the server has the click.
        int ticksToClick = 0;
        while (clicks("terminal") == 0 && ticksToClick < 20) {
            ctx.waitTick();
            ticksToClick++;
        }
        ctx.waitTicks(20);
        int a = clicks("terminal");
        frame(ctx, "sim-30-terminal-one-box");
        look(ctx, second);
        ctx.waitTicks(20);
        int b = clicks("terminal");
        look(ctx, first);
        ctx.waitTicks(20);
        int c = clicks("terminal");
        look(ctx, away);
        ctx.waitTicks(5);
        int d = clicks("terminal");
        look(ctx, first);
        ctx.waitTicks(20);
        int e = clicks("terminal");
        log("terminal triggerbot: first click " + ticksToClick + " tick(s) after turning on; " + a + " click(s) in "
                + (ticksToClick + 20) + " ticks on the first, " + (b - a) + " on the second, " + (c - b)
                + " back on the first, " + (d - c) + " looking away, " + (e - d) + " on the first again");
        check(ticksToClick <= 2, "the click took " + ticksToClick + " ticks to reach the server");
        check(a == 1 && b - a == 1 && c - b == 1 && d - c == 0 && e - d == 0,
                "expected kittycat's one click per terminal x/z (1/1/1/0/0), got " + a + "/" + (b - a) + "/" + (c - b)
                        + "/" + (d - c) + "/" + (e - d));

        // A mob in front of the second terminal: the vanilla crosshair is on the mob, and kittycat clicks only what the
        // crosshair is on.
        look(ctx, away);
        s.runCommand("summon minecraft:zombie 107.6 124 110.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"blocker\"]}");
        ctx.waitTicks(5);
        int before = clicks("terminal");
        look(ctx, second);
        String onCrosshair = crosshairEntity(ctx);
        ctx.waitTicks(10);
        int past = clicks("terminal") - before;
        log("terminal behind a mob: crosshair on " + onCrosshair + ", " + past + " click(s) on the terminal");
        check("Zombie".equals(onCrosshair), "premise: the mob is not in front of the terminal; crosshair on " + onCrosshair);
        check(past == 0, "kittycat's triggerbot clicked a terminal behind a mob " + past + " times");
        s.runCommand("kill @e[tag=blocker]");

        look(ctx, first);
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-6-terminal-hitboxes"));
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = false;
            FlawzerConfig.INSTANCE.terminalTriggerbot = false;
            FlawzerConfig.INSTANCE.terminalShowHitbox = false;
        });
        s.runCommand("kill @e[type=minecraft:armor_stand]");
    }

    /** A Hypixel terminal: the "Inactive Terminal" stand with the "CLICK HERE" stand at its feet, at one x/z. */
    private static void stackedTerminal(TestServerContext s, double x, double z) {
        s.runCommand(String.format(Locale.ROOT, "summon minecraft:armor_stand %.1f 124.35 %.1f {CustomName:\"Inactive Terminal\","
                + "CustomNameVisible:1b,NoGravity:1b}", x, z));
        s.runCommand(String.format(Locale.ROOT, "summon minecraft:armor_stand %.1f 124 %.1f {CustomName:\"CLICK HERE\","
                + "CustomNameVisible:1b,NoGravity:1b}", x, z));
    }

    // ------------------------------------------------------------------------------------------------ rings

    /**
     * P3 rings with particles set to minimal: a jump ring and a bonzo ring ahead, placed with the real commands, and a
     * jump ring 40 blocks away behind a wall (past the old 32-block limit, and hidden from view). Each is checked by
     * the colour of its lines on screen: none with Show Rings off; jump and bonzo colours with it on; the far ring
     * alone still shows; a new colour replaces the old; /fs p3 clear removes them all.
     */
    private void rings(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 200.5, 101, 196.5, 0, 20);
        s.runCommand("fill 190 100 190 215 100 245 minecraft:smooth_stone");
        s.runCommand("fill 190 101 190 215 106 245 minecraft:air");
        s.runCommand("fill 190 101 222 215 104 222 minecraft:stone_bricks");
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.showRings = false;
            c.jumpRings = false;
            c.autoBonzo = false;
            c.bonzoRings = false;
            c.jumpRingColor = 0x55FFFF;
            c.bonzoRingColor = 0xFFAA00;
            c.edgeRingColor = 0x55FF55;
            mc.options.particles().set(ParticleStatus.MINIMAL);
        });
        // Placed the way a player places them: stand there, run the command.
        arrive(ctx, world, 200.5, 101, 203.5, 0, 0);
        command(ctx, "fs ring add 2");
        arrive(ctx, world, 196.5, 101, 207.5, 30, 60);
        command(ctx, "fs ring bonzo 1.5");
        arrive(ctx, world, 204.5, 101, 211.5, 0, 0);
        command(ctx, "fs ring edge 1.5");
        arrive(ctx, world, 203.5, 101, 236.5, 0, 0);
        command(ctx, "fs ring add 2");
        arrive(ctx, world, 200.5, 101, 196.5, 0, 20);
        int placed = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.size());
        String particles = ctx.computeOnClient(mc -> String.valueOf(mc.options.particles().get()));
        check(placed == 4 && particles.equals("MINIMAL"), "premise: 4 rings placed with particles minimal; got " + placed
                + " rings, particles " + particles);
        // The "[FS]" chat replies are aqua, the jump ring colour: clear them so only the rings are counted.
        ctx.runOnClient(mc -> mc.gui.getChat().clearMessages(false));
        ctx.waitTicks(2);

        Path off = ctx.takeScreenshot("flawzer-world-11-rings-off");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.showRings = true);
        ctx.waitTicks(3);
        frame(ctx, "sim-80-rings-as-lines");
        Path on = ctx.takeScreenshot("flawzer-world-12-rings-on");
        visualsOnly(ctx, "ring lines, every ring feature off but Show Rings", 40);
        List<JumpRings.Ring> all = ctx.computeOnClient(mc -> List.copyOf(FlawzerConfig.INSTANCE.rings));
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.rings.removeIf(r -> r.z < 230));
        ctx.waitTicks(3);
        Path farOnly = ctx.takeScreenshot("flawzer-world-13-far-ring-behind-wall");
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.rings.clear();
            FlawzerConfig.INSTANCE.rings.addAll(all);
            FlawzerConfig.INSTANCE.jumpRingColor = 0xFF55FF;
        });
        ctx.waitTicks(3);
        frame(ctx, "sim-81-ring-colour-changed");
        Path recoloured = ctx.takeScreenshot("flawzer-world-14-rings-recoloured");
        command(ctx, "fs p3 clear");
        int left = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.size());
        ctx.runOnClient(mc -> mc.gui.getChat().clearMessages(false));
        ctx.waitTicks(3);
        Path cleared = ctx.takeScreenshot("flawzer-world-15-p3-cleared");

        long[] offPx = {pixelsNear(off, 0x55FFFF), pixelsNear(off, 0xFFAA00), pixelsNear(off, 0x55FF55)};
        long[] onPx = {pixelsNear(on, 0x55FFFF), pixelsNear(on, 0xFFAA00), pixelsNear(on, 0x55FF55)};
        long farPx = pixelsNear(farOnly, 0x55FFFF);
        long[] recolPx = {pixelsNear(recoloured, 0xFF55FF), pixelsNear(recoloured, 0x55FFFF)};
        long[] clearPx = {pixelsNear(cleared, 0xFF55FF), pixelsNear(cleared, 0xFFAA00), pixelsNear(cleared, 0x55FF55)};
        log("rings (particles minimal), jump/bonzo/edge colour pixels: off " + offPx[0] + "/" + offPx[1] + "/" + offPx[2]
                + ", on " + onPx[0] + "/" + onPx[1] + "/" + onPx[2] + "; far ring behind the wall alone " + farPx
                + "; jump recoloured pink " + recolPx[0] + " (old colour " + recolPx[1] + "); after /fs p3 clear " + left
                + " rings, " + clearPx[0] + "/" + clearPx[1] + "/" + clearPx[2]);
        check(offPx[0] < 20 && offPx[1] < 20 && offPx[2] < 20, "ring colours on screen with Show Rings off");
        check(onPx[0] >= 300 && onPx[1] >= 100 && onPx[2] >= 100, "rings not drawn: " + onPx[0] + " jump, " + onPx[1]
                + " bonzo, " + onPx[2] + " edge pixels");
        check(farPx >= 30, "the ring 40 blocks away behind the wall is not drawn: " + farPx);
        check(recolPx[0] >= 300 && recolPx[1] < 20, "new jump ring colour not used: " + recolPx[0] + " new, " + recolPx[1] + " old");
        check(left == 0 && clearPx[0] < 20 && clearPx[1] < 20 && clearPx[2] < 20, "/fs p3 clear left " + left
                + " rings and " + clearPx[0] + "/" + clearPx[1] + "/" + clearPx[2] + " ring pixels");

        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.showRings = false;
            FlawzerConfig.INSTANCE.jumpRingColor = 0x55FFFF;
            mc.options.particles().set(ParticleStatus.ALL);
        });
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
        frame(ctx, "sim-40-red-cauldron-placed");
        check(placed == 1, "expected exactly 1 click on the red cauldron, got " + placed);

        // Spawn boxes: nothing until Necron's last line, then the five spots (the red one in reach here). The cauldron
        // triggerbot goes off, so only the drawing runs.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.relicRenderSpawnBox = true;
            FlawzerConfig.INSTANCE.cauldronTriggerbot = false;
        });
        arrive(ctx, world, 21.5, 30, 62.5, 180, 30);
        s.runCommand("fill 16 5 55 26 5 66 minecraft:stone");
        s.runCommand("fill 16 6 55 26 10 66 minecraft:air");
        arrive(ctx, world, 21.0, 6, 61.6, 180, 45);
        s.runCommand("tellraw @a \"[BOSS] Necron: All this, for nothing...\"");
        ctx.runOnClient(mc -> mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(21.0, 6.81, 60.0)));
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-7-relic-spawn-box"));
        visualsOnly(ctx, "relic spawn boxes, cauldron triggerbot off", 40);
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
            c.starTracerWidth = 2f;
            c.starTracerColor = 0xFFAA00;
        });
        ctx.waitTicks(10);
        check(tracerCount(ctx) == 0, "tracers before SkyBlock and a dungeon run");

        // On SkyBlock, in a run.
        s.runCommand("scoreboard objectives add sb dummy \"SKYBLOCK\"");
        s.runCommand("scoreboard objectives setdisplay sidebar sb");
        s.runCommand("tellraw @a \"[NPC] Mort: Here, I found this map when I first entered the dungeon.\"");
        ctx.waitTicks(10);
        int four = tracerCount(ctx);
        frame(ctx, "sim-59-star-mobs-4-left-no-tracers");
        check(four == 0, "tracers with 4 starred mobs left in the room (tracer when left = 3): " + four);

        s.runCommand("kill @e[tag=m4]");
        s.runCommand("kill @e[tag=m4s]");
        ctx.waitTicks(10);
        int three = tracerCount(ctx);
        frame(ctx, "sim-60-star-tracers-3-left");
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
        Path healthShot = ctx.takeScreenshot("flawzer-world-8-star-tracers");
        log("screenshot " + healthShot);
        visualsOnly(ctx, "star mob tracers to the last 3 mobs", 40);
        tracerStyleInWorld(ctx, healthShot);

        // The clear is over once the boss starts: blood cleared, then a boss line.
        s.runCommand("tellraw @a \"[BOSS] The Watcher: You have proven yourself. You may pass.\"");
        s.runCommand("tellraw @a \"[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!\"");
        ctx.waitTicks(10);
        int boss = tracerCount(ctx);
        log("star mob tracers after the boss started: " + boss);
        check(boss == 0, "tracers still drawn in the boss: " + boss);
        s.runCommand("scoreboard objectives remove sb");
    }

    /**
     * The same 3 tracers with Health colours off, in pink: at width 1, then width 8. Every tracer must be pink, the
     * screenshots must show pink lines (none in the health-coloured shot before), and width 8 must cover several times
     * the pixels width 1 does.
     */
    private void tracerStyleInWorld(ClientGameTestContext ctx, Path healthShot) {
        int pink = 0xFF55FF;
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.starHealthColors = false;
            c.starTracerColor = pink;
            c.starTracerWidth = 1f;
        });
        ctx.waitTicks(5);
        boolean allPink = ctx.computeOnClient(mc -> {
            Map<Integer, Integer> targets = tracerTargets();
            return targets.size() == 3 && targets.values().stream().allMatch(v -> v == pink);
        });
        Path thin = ctx.takeScreenshot("flawzer-world-9-tracers-pink-width-1");
        log("screenshot " + thin);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.starTracerWidth = 8f);
        ctx.waitTicks(5);
        frame(ctx, "sim-61-star-tracers-pink-width-8");
        Path thick = ctx.takeScreenshot("flawzer-world-10-tracers-pink-width-8");
        log("screenshot " + thick);

        long before = pixelsNear(healthShot, pink);
        long thinPx = pixelsNear(thin, pink);
        long thickPx = pixelsNear(thick, pink);
        log("tracer style in the world: 3 tracers all #FF55FF: " + allPink + "; pink pixels: health colours " + before
                + ", width 1 " + thinPx + ", width 8 " + thickPx);
        check(allPink, "with Health colours off every tracer should be the picked colour");
        check(thinPx >= 150 && before * 10 < thinPx, "width-1 pink tracers not on screen: " + thinPx
                + " pink pixels (health-coloured shot had " + before + ")");
        check(thickPx >= thinPx * 3, "width 8 should draw much thicker lines than width 1: " + thickPx + " vs " + thinPx);

        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.starHealthColors = true;
            c.starTracerColor = 0xFFAA00;
            c.starTracerWidth = 2f;
        });
    }

    /** Pixels in a screenshot within 40 per channel of {@code rgb}. */
    private static long pixelsNear(Path png, int rgb) {
        try {
            BufferedImage img = ImageIO.read(png.toFile());
            long n = 0;
            for (int py = 0; py < img.getHeight(); py++) {
                for (int px = 0; px < img.getWidth(); px++) {
                    int p = img.getRGB(px, py);
                    if (Math.abs(channel(p, 16) - channel(rgb, 16)) <= 40 && Math.abs(channel(p, 8) - channel(rgb, 8)) <= 40
                            && Math.abs(channel(p, 0) - channel(rgb, 0)) <= 40) {
                        n++;
                    }
                }
            }
            return n;
        } catch (IOException e) {
            throw new AssertionError("could not read " + png, e);
        }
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

    private static Set<Integer> targetIds() {
        return tracerTargets().keySet();
    }

    /** Mob id to tracer colour (RGB), as the highlighter is drawing them right now. */
    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer> tracerTargets() {
        try {
            Field f = Class.forName("dev.flawzer.addons.feature.visuals.StarMobHighlighter").getDeclaredField("tracerTargets");
            f.setAccessible(true);
            return (Map<Integer, Integer>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not read StarMobHighlighter.tracerTargets", e);
        }
    }

    // ------------------------------------------------------------------------------------------- superboom

    private static final BlockPos GATE_MARKER = new BlockPos(103, 134, 123);

    /**
     * Superboom at the first F7 P3 gate, built where it is (its wall from x 95 to 106, y 114 to 134, z 122 to 124; its
     * marker block at 103 134 123; the floor of the section at y 113), in a dungeon by the sidebar, with Superboom TNT in
     * slot 5 and a stick in hand. Each case looks
     * away and back (one boom per look) and counts the TNT right-clicks the server gets:
     * off: none; gates on, gate standing: one, and the hand back on slot 1; the gate destroyed: none; cracked walls on
     * instead: one; range 0 and looking at the floor in front of the wall: none, range 1: one; a marked plain block with
     * marked blocks on: one, with it off: none. All with no 0-tick swap on the wire.
     */
    private void superboom(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        // Creative while the place is built (a teleport into thin air falls), survival only once standing on it.
        arrive(ctx, world, 101.5, 114, 118.5, 0, 0);
        s.runCommand("fill 94 113 112 107 113 121 minecraft:smooth_stone");
        s.runCommand("fill 94 114 112 107 119 121 minecraft:air");
        s.runCommand("fill 98 114 122 104 117 122 minecraft:cracked_stone_bricks");
        s.runCommand("setblock 103 134 123 minecraft:cracked_stone_bricks");
        s.runCommand("setblock 104 114 117 minecraft:stone");
        s.runCommand("scoreboard objectives add fsb dummy \"SKYBLOCK\"");
        s.runCommand("scoreboard objectives setdisplay sidebar fsb");
        s.runCommand("team add fsbdungeon");
        s.runCommand("team modify fsbdungeon prefix \"The Catacombs (F7)\"");
        s.runCommand("team join fsbdungeon cata");
        s.runCommand("scoreboard players set cata fsb 1");
        // A lone cracked block: not a 2x2 wall, so never a target.
        s.runCommand("setblock 99 114 116 minecraft:cracked_stone_bricks");
        arrive(ctx, world, 101.5, 114, 118.5, 0, 0);
        ctx.waitTicks(10);
        s.runCommand("gamemode survival @p");
        s.runCommand("clear @p");
        s.runCommand("item replace entity @p hotbar.0 with minecraft:stick");
        s.runCommand("item replace entity @p hotbar.4 with minecraft:tnt[custom_name=\"Superboom TNT\",custom_data={id:\"SUPERBOOM_TNT\"}] 16");
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.superboom = false;
            c.superboomGates = true;
            c.superboomCrackedWalls = false;
            c.superboomMarked = false;
            c.superboomRange = 1;
            c.superboomAutoSwap = true;
            c.superboomBlocks.clear();
            mc.player.getInventory().setSelectedSlot(0);
        });
        ctx.waitTicks(30);
        // Cracked walls only during the clear: Mort's opening line starts one.
        s.runCommand("tellraw @a \"[NPC] Mort: Here, I found this map when I first entered the dungeon.\"");
        ctx.waitTicks(5);
        boolean dungeon = ctx.computeOnClient(mc -> dev.flawzer.addons.util.SkyblockState.isInDungeon()
                && dev.flawzer.addons.util.DungeonRun.inClear());
        Vec3 lone = new Vec3(99.5, 114.5, 117.0);
        Vec3 wall = new Vec3(100.5, 115.5, 122.0);
        Vec3 floor = new Vec3(100.5, 114.0, 121.5);
        Vec3 marked = new Vec3(104.0, 114.5, 117.5);
        Vec3 away = new Vec3(101.5, 121.0, 110.0);
        look(ctx, wall);
        String onWall = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b ? b.getBlockPos().toShortString() : "none");
        String alive = ctx.computeOnClient(mc -> mc.player.isAlive() + " " + (mc.screen == null ? "no screen" : mc.screen.getClass().getSimpleName())
                + " " + mc.player.blockPosition().toShortString());
        check(dungeon && onWall.equals("100, 115, 122") && alive.equals("true no screen 101, 114, 118"),
                "premise: alive on the platform, in a dungeon, looking at the gate wall; got dungeon " + dungeon
                        + ", crosshair on " + onWall + ", player " + alive);

        ctx.runOnClient(mc -> PacketTrace.start());
        int off = boomAt(ctx, world, away, wall);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.superboom = true);
        int gate = boomAt(ctx, world, away, wall);
        int slot = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
        frame(ctx, "sim-90-superboom-gate");
        // Within 5 s of a gate boom, aiming at it again does nothing; after, it does.
        int gateAgain = boomAt(ctx, world, away, wall);
        ctx.waitTicks(100);
        int gateLater = boomAt(ctx, world, away, wall);
        s.runCommand("setblock 103 134 123 minecraft:air");
        int destroyed = boomAt(ctx, world, away, wall);
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.superboomGates = false;
            FlawzerConfig.INSTANCE.superboomCrackedWalls = true;
        });
        int cracked = boomAt(ctx, world, away, wall);
        int loneBlock = boomAt(ctx, world, away, lone);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.superboomRange = 0);
        int floorRange0 = boomAt(ctx, world, away, floor);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.superboomRange = 1);
        int floorRange1 = boomAt(ctx, world, away, floor);
        // The boss started: no longer the clear, so no cracked walls.
        s.runCommand("tellraw @a \"[BOSS] The Watcher: You have proven yourself. You may pass.\"");
        s.runCommand("tellraw @a \"[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!\"");
        ctx.waitTicks(5);
        int inBoss = boomAt(ctx, world, away, wall);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.superboomCrackedWalls = false);
        look(ctx, marked);
        command(ctx, "fs boom add");
        int markedOff = boomAt(ctx, world, away, marked);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.superboomMarked = true);
        int markedOn = boomAt(ctx, world, away, marked);
        look(ctx, marked);
        ctx.waitTicks(3);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-16-superboom-marked"));
        ctx.runOnClient(mc -> PacketTrace.stop());
        SwapCheck.Result r = SwapCheck.run();
        r.offending().forEach(line -> log("  0-tick swap in one server tick: " + line));
        log("superboom left-clicks: off " + off + ", gate standing " + gate + " (hand back on slot " + (slot + 1)
                + "), same gate again within 5 s " + gateAgain + " / after 5 s " + gateLater + ", gate destroyed " + destroyed
                + ", cracked wall " + cracked + ", lone cracked block " + loneBlock + ", floor in front with range 0 "
                + floorRange0 + " / range 1 " + floorRange1 + ", cracked wall after the boss started " + inBoss
                + ", marked block with marked off " + markedOff + " / on " + markedOn + "; swap check: " + r.summary());
        check(off == 0 && gate == 1 && slot == 0 && gateAgain == 0 && gateLater == 1 && destroyed == 0 && cracked == 1
                        && loneBlock == 0 && floorRange0 == 0 && floorRange1 == 1 && inBoss == 0 && markedOff == 0 && markedOn == 1,
                "superboom targets: expected 0/1/slot 1/0/1/0/1/0/0/1/0/0/1, got " + off + "/" + gate + "/slot " + (slot + 1)
                        + "/" + gateAgain + "/" + gateLater + "/" + destroyed + "/" + cracked + "/" + loneBlock + "/"
                        + floorRange0 + "/" + floorRange1 + "/" + inBoss + "/" + markedOff + "/" + markedOn);
        check(r.uses() >= 5 && r.sameTick() == 0, r.sameTick() + " server tick(s) changed the held slot and used the TNT "
                + "(0-tick swap), over " + r.uses() + " uses");
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.superboom = false;
            FlawzerConfig.INSTANCE.superboomMarked = false;
            FlawzerConfig.INSTANCE.superboomBlocks.clear();
        });
        s.runCommand("scoreboard objectives remove fsb");
        s.runCommand("gamemode creative @p");
    }

    /**
     * Look away, then at {@code target} for 30 ticks; how many TNT right-clicks the server got. Placed TNT is cleared
     * afterwards, so the next case looks at the same blocks.
     */
    private static int boomAt(ClientGameTestContext ctx, TestSingleplayerContext world, Vec3 away, Vec3 target) {
        look(ctx, away);
        ctx.waitTicks(5);
        int before = clicks("superboom");
        look(ctx, target);
        ctx.waitTicks(30);
        int booms = clicks("superboom") - before;
        world.getServer().runCommand("fill 94 113 112 107 119 123 minecraft:air replace minecraft:tnt");
        ctx.waitTicks(3);
        return booms;
    }

    // ------------------------------------------------------------------------------------------- dungeon breaker

    private static final String GIVE_BREAKER =
            "item replace entity @p hotbar.0 with minecraft:diamond_pickaxe[custom_name=\"Dungeonbreaker\",custom_data={id:\"DUNGEONBREAKER\"}]";
    private static final String GIVE_PLAIN_PICK =
            "item replace entity @p hotbar.1 with minecraft:diamond_pickaxe[custom_name=\"Diamond Pickaxe\"]";

    /**
     * A stone-brick wall, highlighted with the chat commands while looking at each block, mined in survival. Holding
     * the Dungeonbreaker on a highlighted block mines it; an unhighlighted block, or a plain pickaxe, is left alone.
     * Export, clear and import round-trip the list through the clipboard.
     */
    private void dungeonBreaker(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 305.5, 101, 302.5, 0, 0);
        s.runCommand("fill 300 100 298 310 100 310 minecraft:polished_andesite");
        s.runCommand("fill 300 101 298 310 106 310 minecraft:air");
        s.runCommand("fill 301 101 305 309 104 305 minecraft:stone_bricks");
        arrive(ctx, world, 305.5, 101, 302.5, 0, 0);
        s.runCommand("gamemode survival @p");
        s.runCommand("clear @p");
        s.runCommand(GIVE_BREAKER);
        s.runCommand(GIVE_PLAIN_PICK);
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.dungeonBreakerBlocks.clear();
            c.dungeonBreaker = true;
            c.dungeonBreakerTriggerbot = false;
            c.dungeonBreakerHighlight = true;
        });
        ctx.waitTicks(5);
        String held = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getHoverName().getString());
        check(held.equals("Dungeonbreaker") && isBlock(world, new BlockPos(305, 101, 305), Blocks.STONE_BRICKS),
                "premise: holding the Dungeonbreaker in front of the wall; holding '" + held + "'");

        // Highlight a 2x2 doorway with the commands, each while looking at its block.
        BlockPos[] door = {new BlockPos(305, 101, 305), new BlockPos(305, 102, 305),
                new BlockPos(304, 101, 305), new BlockPos(304, 102, 305)};
        String[] colours = {"red", "#FFAA00", "55FF55", "aqua"};
        for (int i = 0; i < door.length; i++) {
            look(ctx, Vec3.atCenterOf(door[i]).add(0, 0, -0.5));
            check(crosshairOn(ctx, door[i]), "premise: crosshair is not on " + door[i].toShortString());
            command(ctx, "fs blocks add " + colours[i]);
        }
        BlockPos extra = new BlockPos(307, 102, 305);
        look(ctx, Vec3.atCenterOf(extra).add(0, 0, -0.5));
        command(ctx, "fs blocks add blue");
        command(ctx, "fs blocks color gold");
        int afterAdd = highlightCount(ctx);
        String extraColour = highlightColour(ctx, extra);
        command(ctx, "fs blocks color cyan");
        String cyan = highlightColour(ctx, extra);
        command(ctx, "fs blocks color light blue");
        String lightBlue = highlightColour(ctx, extra);
        command(ctx, "fs blocks color Light_Blue");
        String lightBlueAgain = highlightColour(ctx, extra);
        command(ctx, "fs blocks remove");
        int afterRemove = highlightCount(ctx);
        log("dungeon breaker commands: " + afterAdd + " highlighted after add, recoloured to " + extraColour
                + ", cyan " + cyan + ", light blue " + lightBlue + " (Light_Blue " + lightBlueAgain + "), "
                + afterRemove + " after remove");
        check(afterAdd == 5 && extraColour.equals("FFAA00") && afterRemove == 4,
                "add/color/remove: expected 5, FFAA00, 4; got " + afterAdd + ", " + extraColour + ", " + afterRemove);
        check(cyan.equals("00FFFF") && lightBlue.equals("55CCFF") && lightBlueAgain.equals("55CCFF"),
                "cyan / light blue names: got " + cyan + ", " + lightBlue + ", " + lightBlueAgain);

        // Export, clear, import: the same list comes back.
        command(ctx, "fs blocks export");
        String exported = ctx.computeOnClient(mc -> mc.keyboardHandler.getClipboard());
        command(ctx, "fs blocks clear");
        int cleared = highlightCount(ctx);
        command(ctx, "fs blocks import");
        int imported = highlightCount(ctx);
        ctx.runOnClient(mc -> mc.keyboardHandler.setClipboard(""));
        command(ctx, "fs blocks export");
        String reexported = ctx.computeOnClient(mc -> mc.keyboardHandler.getClipboard());
        log("export/import: " + exported.length() + " chars exported, " + cleared + " after clear, " + imported
                + " after import, round trip " + (exported.equals(reexported) ? "identical" : "DIFFERENT"));
        check(cleared == 0 && imported == 4 && exported.equals(reexported) && exported.contains("\"color\":\"#FF5555\""),
                "export/import did not round-trip: " + exported + " / " + reexported);

        look(ctx, Vec3.atCenterOf(door[0]).add(0, 0, -0.5));
        frame(ctx, "sim-70-dungeon-breaker-highlights");
        visualsOnly(ctx, "Dungeon Breaker highlights, Dungeonbreaker in hand on a highlighted block, triggerbot off", 40);

        // Control 1: triggerbot on, Dungeonbreaker in hand, looking at an unhighlighted brick: nothing is mined.
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerTriggerbot = true);
        BlockPos plain = new BlockPos(307, 101, 305);
        look(ctx, Vec3.atCenterOf(plain).add(0, 0, -0.5));
        ctx.waitTicks(30);
        boolean plainHeld = ctx.computeOnClient(mc -> mc.options.keyAttack.isDown());
        check(isBlock(world, plain, Blocks.STONE_BRICKS) && !plainHeld, "an unhighlighted block was mined");

        // Control 2: a plain diamond pickaxe on a highlighted block: nothing is mined.
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
        look(ctx, Vec3.atCenterOf(door[0]).add(0, 0, -0.5));
        ctx.waitTicks(30);
        check(isBlock(world, door[0], Blocks.STONE_BRICKS), "a highlighted block was mined without the Dungeonbreaker");

        // The real thing: the Dungeonbreaker mines each highlighted block it looks at, then lets go.
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        StringBuilder ticks = new StringBuilder();
        for (int i = 0; i < door.length; i++) {
            BlockPos target = door[i];
            look(ctx, Vec3.atCenterOf(target).add(0, 0, -0.5));
            int t = 0;
            while (isBlock(world, target, Blocks.STONE_BRICKS) && t < 60) {
                if (i == 0 && t % 2 == 0 && t <= 12) {
                    frame(ctx, String.format(Locale.ROOT, "sim-71-mining-%02d-fast", t));
                }
                ctx.waitTick();
                t++;
            }
            check(!isBlock(world, target, Blocks.STONE_BRICKS), "highlighted block " + target.toShortString() + " not mined in 60 ticks");
            ticks.append(' ').append(t);
        }
        ctx.waitTicks(3);
        frame(ctx, "sim-72-doorway-mined");
        look(ctx, Vec3.atCenterOf(plain).add(0, 0, -0.5));
        ctx.waitTicks(5);
        boolean stillHeld = ctx.computeOnClient(mc -> mc.options.keyAttack.isDown());
        log("dungeon breaker: 4 highlighted blocks mined, ticks each:" + ticks + "; unhighlighted brick and plain pickaxe "
                + "left alone; left click held afterwards: " + stillHeld);
        check(!stillHeld && isBlock(world, plain, Blocks.STONE_BRICKS), "left click still held, or the plain brick was mined");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreaker = false);
        s.runCommand("gamemode creative @p");
    }

    private static void command(ClientGameTestContext ctx, String command) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand(command));
        ctx.waitTicks(2);
    }

    /** The highlight colour at {@code pos} as RRGGBB, or "none". */
    private static String highlightColour(ClientGameTestContext ctx, BlockPos pos) {
        return ctx.computeOnClient(mc -> {
            for (var b : FlawzerConfig.INSTANCE.dungeonBreakerBlocks) {
                if (b.x == pos.getX() && b.y == pos.getY() && b.z == pos.getZ()) {
                    return String.format(Locale.ROOT, "%06X", b.color);
                }
            }
            return "none";
        });
    }

    private static int highlightCount(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerBlocks.size());
    }

    /** What a player standing still sends anyway: movement, the tick marker, and replies the client always gives. */
    private static final Set<String> IDLE_PACKETS = Set.of("move_player_pos", "move_player_rot", "move_player_pos_rot",
            "move_player_status_only", "client_tick_end", "keep_alive", "pong", "chunk_batch_received");

    /**
     * Visual-only proof: for {@code ticks} ticks, with the visual on screen and nothing else of the mod running, the
     * client sends nothing but a standing player's idle traffic. Logs every packet type it saw, with counts.
     */
    private static void visualsOnly(ClientGameTestContext ctx, String what, int ticks) {
        ctx.runOnClient(mc -> PacketTrace.start());
        ctx.waitTicks(ticks);
        ctx.runOnClient(mc -> PacketTrace.stop());
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (int t = 0; t < PacketTrace.tickCount(); t++) {
            for (String packet : PacketTrace.sentOn(t)) {
                counts.merge(packet, 1, Integer::sum);
            }
        }
        List<String> other = counts.keySet().stream().filter(packet -> !IDLE_PACKETS.contains(packet)).toList();
        log("visual only, " + what + ": " + ticks + " ticks sent " + counts
                + (other.isEmpty() ? " (idle traffic only)" : "; NOT IDLE: " + other));
        check(counts.getOrDefault("client_tick_end", 0) >= ticks - 2, "premise: the trace did not record " + ticks
                + " ticks: " + counts);
        check(other.isEmpty(), what + " sent " + other + " while only drawing");
    }

    /** One frame of the simulation strip: the screen right now. */
    private static void frame(ClientGameTestContext ctx, String name) {
        log("screenshot " + ctx.takeScreenshot(name));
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
        // Superboom is a left-click on a block with the TNT in hand.
        net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (player instanceof ServerPlayer && player.getItemInHand(hand).is(net.minecraft.world.item.Items.TNT)) {
                serverClicks.computeIfAbsent("superboom", k -> new AtomicInteger()).incrementAndGet();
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
        c.dungeonBreaker = false;
        c.jumpRings = c.autoBonzo = c.bonzoRings = c.showRings = false;
        c.superboom = false;
        c.rings.clear();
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
