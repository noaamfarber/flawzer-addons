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
            String where = ctx.computeOnClient(mc -> mc.player.isAlive() + " " + mc.gui.screen() + " "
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
            miscHuds(ctx, world);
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
            c.starTracerAt = 3;
            c.starHealthColors = true;
            c.starTracerWidth = 2f;
            c.starTracerColor = 0xFFAA00;
        });
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.menuSizeOn = false);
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
            {"3", "top", "flawzer-gui-17-misc"},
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
        String p3 = ctx.computeOnClient(mc -> mc.gui.screen() instanceof FlawzerGui ? "open" : "closed");
        check(p3.equals("open"), "the menu closed while clicking through it");
        ringColoursInMenu(ctx, scale, x, y, w, h);
        tracerStyleInMenu(ctx, scale, x, y, w, h);
        foldInMenu(ctx, scale, x, y, w, h);
        swapOptionsInMenu(ctx, scale, x, y);
        searchInMenu(ctx, scale, x, y);
        ringSetsInMenu(ctx, scale, x, y);
        ringSetManagerInMenu(ctx, scale);
        menuSizeInMenu(ctx, scale);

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

    /** Where the menu drew this card header or option row on its last frame (top edge, GUI pixels). */
    private static int rowTop(ClientGameTestContext ctx, String name) {
        int top = ctx.computeOnClient(mc -> FlawzerGui.rowTop(name));
        check(top >= 0, "premise: the menu did not draw \"" + name + "\"");
        return top;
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
        // Ring Sets, below Show Rings, folded: Show Rings then ends the scrolled view, as this check expects.
        ctx.runOnClient(mc -> {
            if (!FlawzerConfig.INSTANCE.collapsedFeatures.contains("Ring Sets")) {
                FlawzerConfig.INSTANCE.collapsedFeatures.add("Ring Sets");
            }
        });
        clickCategory(ctx, scale, x, y, 1);
        scrollToBottom(ctx, scale, x, y, w, h);
        // The pickers are folded: swatch and presets only.
        int bonzoTop = rowTop(ctx, "Bonzo ring colour");
        int jumpTop = rowTop(ctx, "Jump ring colour");
        int tx1 = barsX(x, w)[0];
        double presetY = FlawzerGui.PRESET_Y_FOLDED + FlawzerGui.PRESET_SIZE / 2.0;
        click(ctx, scale, tx1 + 6 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0, jumpTop + presetY);
        click(ctx, scale, tx1 + 3 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0, bonzoTop + presetY);
        int[] picked = ctx.computeOnClient(mc -> new int[]{FlawzerConfig.INSTANCE.jumpRingColor, FlawzerConfig.INSTANCE.bonzoRingColor});
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.collapsedFeatures.remove("Ring Sets"));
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
        int colourTop = rowTop(ctx, "Tracer colour");
        int widthTop = rowTop(ctx, "Tracer width");
        int tx1 = barsX(x, w)[0];
        int tx2 = barsX(x, w)[1];

        click(ctx, scale, tx1 + 6 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0,
                colourTop + FlawzerGui.PRESET_Y_FOLDED + FlawzerGui.PRESET_SIZE / 2.0);
        int pink = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerColor);
        // Open the hue and shade bars by clicking the swatch (folded by default). The picker's top stays where it is.
        click(ctx, scale, tx2 - FlawzerGui.SWITCH_W / 2.0, colourTop + FlawzerGui.SWATCH_Y);
        click(ctx, scale, tx1 + (tx2 - tx1) / 3.0, colourTop + FlawzerGui.HUE_Y);
        int hueGreen = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerColor);
        click(ctx, scale, tx1 + (tx2 - tx1) / 2.0, colourTop + FlawzerGui.SHADE_Y);
        int fullGreen = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starTracerColor);
        click(ctx, scale, tx1 + (tx2 - tx1) * 7.0 / 9.0, widthTop + FlawzerGui.SLIDER_KNOB_Y);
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
    /**
     * Dungeons: the swap options show only once their switch is on. Swap delay (Dungeon Breaker and Superboom) only with
     * Auto swap; Swap back delay only with Auto swap and Swap back.
     */
    private void swapOptionsInMenu(ClientGameTestContext ctx, int scale, int x, int y) {
        clickCategory(ctx, scale, x, y, 0);
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.collapsedFeatures.remove("Dungeon Breaker");
            c.collapsedFeatures.remove("Superboom");
            c.dungeonBreakerAutoSwap = false;
            c.dungeonBreakerSwapBack = true;
            c.superboomAutoSwap = false;
            c.superboomSwapBack = true;
        });
        ctx.waitTicks(5);
        String allOff = shownRows(ctx);
        int sbAllOff = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Superboom"));
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-12-swap-options-hidden"));
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.dungeonBreakerAutoSwap = true;
            FlawzerConfig.INSTANCE.dungeonBreakerSwapBack = false;
        });
        ctx.waitTicks(5);
        String dbNoBack = shownRows(ctx);
        int sbNoBack = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Superboom"));
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerSwapBack = true);
        ctx.waitTicks(5);
        String dbBack = shownRows(ctx);
        int sbBack = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Superboom"));
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-13-swap-options-shown"));
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.dungeonBreakerAutoSwap = false;
            FlawzerConfig.INSTANCE.superboomAutoSwap = true;
        });
        ctx.waitTicks(5);
        String sbOn = shownRows(ctx);
        log("swap options in the menu: all off " + allOff + "; Dungeon Breaker auto swap, swap back off " + dbNoBack
                + " (Superboom card " + (sbNoBack - sbAllOff) + " px lower); swap back on " + dbBack + " ("
                + (sbBack - sbAllOff) + " px); only Superboom auto swap " + sbOn);
        check(allOff.equals("Range -, Swap delay -, Swap back delay -"),
                "with both auto swaps off, swap options still show: " + allOff);
        // Its Range row shares the name with Superboom's (drawn later): the card's growth below shows it.
        check(!dbNoBack.contains("Swap delay -") && dbNoBack.endsWith("Swap back delay -"),
                "Dungeon Breaker auto swap on, swap back off: " + dbNoBack);
        check(sbNoBack - sbAllOff == 2 * FlawzerGui.SLIDER_H + FlawzerGui.TOGGLE_H
                && sbBack - sbAllOff == 3 * FlawzerGui.SLIDER_H + FlawzerGui.TOGGLE_H && !dbBack.contains("Swap back delay -"),
                "the Dungeon Breaker card did not grow by Range, Swap delay, Swap back (and Swap back delay)");
        check(!sbOn.contains("Swap delay -") && !sbOn.contains("Swap back delay -"),
                "Superboom auto swap on: its Swap delay and Swap back delay should show: " + sbOn);
    }

    /**
     * The search box searches every category, not only the open one. On Dungeons, typing (real key presses) "re-jump"
     * shows Jump Rings and Edge Rings from P3, and no Dungeons card; "tracer" shows the Visuals card. A result works
     * like the card itself: searching "square" and clicking Square rings turns it on. Backspace edits, Escape clears the
     * search (the menu stays open), and picking a category leaves the search.
     */
    private void searchInMenu(ClientGameTestContext ctx, int scale, int x, int y) {
        clickCategory(ctx, scale, x, y, 0);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.squareJumpRings = false);
        ctx.waitTicks(3);
        ctx.getInput().typeChars("re-jump");
        ctx.waitTicks(5);
        String q1 = ctx.computeOnClient(mc -> ((FlawzerGui) mc.gui.screen()).query());
        int results1 = ctx.computeOnClient(mc -> FlawzerGui.lastResults());
        int jumpTop = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Jump Rings"));
        int edgeTop = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Edge Rings"));
        int leverTop = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Lever Triggerbot"));
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(3);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-14-search-rejump"));
        // Backspace back to "re-", then "tracer" instead.
        for (int i = 0; i < 7; i++) {
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE);
        }
        ctx.getInput().typeChars("tracer");
        ctx.waitTicks(5);
        String q2 = ctx.computeOnClient(mc -> ((FlawzerGui) mc.gui.screen()).query());
        int tracerTop = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Tracer to Last Mobs"));
        String shortcuts = searchShortcuts(ctx);
        log("search shortcuts: " + shortcuts);
        check(shortcuts.equals("all [0, 6, 6] | copied tracer | typed x | pasted tracer | cut  clip tracer | pasted tracer"
                + " | ctrl+backspace  | re jump, ctrl+left [3, 3, 3] | ctrl+backspace jump | shift+left [3, 4, 3] | delete jum"
                + " | back tracer"), "chat shortcuts in the search box: " + shortcuts);
        // Escape: clears the search, the menu stays.
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        String afterEsc = ctx.computeOnClient(mc -> mc.gui.screen() instanceof FlawzerGui gui ? "open, query \"" + gui.query() + "\""
                : "closed");
        // A result is the card itself: Square rings found from Dungeons, clicked on.
        ctx.getInput().typeChars("square");
        ctx.waitTicks(5);
        int squareTop = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Square rings"));
        check(squareTop >= 0, "searching \"square\" did not show Square rings");
        click(ctx, scale, x + FlawzerGui.SIDEBAR_W + FlawzerGui.CONTENT_PAD + 40, squareTop + FlawzerGui.TOGGLE_H / 2.0);
        boolean squareOn = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.squareJumpRings);
        // Picking a category leaves the search.
        clickCategory(ctx, scale, x, y, 2);
        ctx.waitTicks(3);
        String afterCategory = ctx.computeOnClient(mc -> ((FlawzerGui) mc.gui.screen()).query());
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.squareJumpRings = false);
        log("search: \"" + q1 + "\" on Dungeons -> " + results1 + " card(s), Jump Rings at " + jumpTop + ", Edge Rings at "
                + edgeTop + ", Lever Triggerbot " + (leverTop < 0 ? "not shown" : "at " + leverTop) + "; backspace, then \""
                + q2 + "\" -> Tracer to Last Mobs at " + tracerTop + "; Escape -> " + afterEsc + "; \"square\" -> Square"
                + " rings clicked on: " + squareOn + "; picking Visuals -> query \"" + afterCategory + "\"");
        check(q1.equals("re-jump") && jumpTop >= 0 && edgeTop >= 0 && leverTop < 0 && results1 == 2,
                "searching re-jump from Dungeons should show exactly the 2 P3 ring cards");
        check(q2.equals("tracer") && tracerTop >= 0, "searching tracer should show the Visuals card");
        check(afterEsc.equals("open, query \"\""), "Escape should clear the search and keep the menu: " + afterEsc);
        check(squareOn, "clicking Square rings in the search results did not turn it on");
        check(afterCategory.isEmpty(), "picking a category should leave the search");
    }

    /**
     * Chat shortcuts in the menu search, from "tracer": Ctrl+A selects it all, Ctrl+C copies it, typing replaces the
     * selection, Ctrl+V pastes, Home then Shift+End selects all and Ctrl+X cuts it, Ctrl+Backspace deletes a word,
     * Ctrl+Left jumps a word, Shift+Left selects one character, Delete removes it. Ends on "tracer" again.
     */
    private static String searchShortcuts(ClientGameTestContext ctx) {
        final int ctrl = com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
        final int shift = com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
        StringBuilder out = new StringBuilder();
        java.util.function.Function<String, String> q = label -> ctx.computeOnClient(mc ->
                label + " " + ((FlawzerGui) mc.gui.screen()).query());
        java.util.function.BiConsumer<Integer, Integer> press = (key, mods) -> ctx.runOnClient(mc ->
                ((FlawzerGui) mc.gui.screen()).pressForTest(key, mods));
        java.util.function.Supplier<String> sel = () -> ctx.computeOnClient(mc ->
                java.util.Arrays.toString(((FlawzerGui) mc.gui.screen()).selectionForTest()));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_A, ctrl);
        out.append("all ").append(sel.get());
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_C, ctrl);
        out.append(" | copied ").append(ctx.<String, RuntimeException>computeOnClient(mc -> mc.keyboardHandler.getClipboard()));
        ctx.getInput().typeChars("x");
        ctx.waitTicks(2);
        out.append(" | ").append(q.apply("typed"));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_A, ctrl);
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_V, ctrl);
        out.append(" | ").append(q.apply("pasted"));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_HOME, 0);
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_END, shift);
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_X, ctrl);
        out.append(" | ").append(q.apply("cut")).append(" clip ").append(ctx.<String, RuntimeException>computeOnClient(mc -> mc.keyboardHandler.getClipboard()));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_V, ctrl);
        out.append(" | ").append(q.apply("pasted"));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE, ctrl);
        out.append(" | ").append(q.apply("ctrl+backspace"));
        ctx.getInput().typeChars("re jump");
        ctx.waitTicks(2);
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_LEFT, ctrl);
        out.append(" | ").append(q.apply("").trim()).append(", ctrl+left ").append(sel.get());
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE, ctrl);
        out.append(" | ").append(q.apply("ctrl+backspace"));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_END, 0);
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_LEFT, shift);
        out.append(" | shift+left ").append(sel.get());
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_DELETE, 0);
        out.append(" | ").append(q.apply("delete"));
        press.accept(com.mojang.blaze3d.platform.InputConstants.KEY_A, ctrl);
        ctx.getInput().typeChars("tracer");
        ctx.waitTicks(3);
        out.append(" | ").append(q.apply("back"));
        return out.toString();
    }

    /**
     * Menu size 200%: reopened, the menu is drawn at twice the scale (its window measured in menu pixels is laid out
     * for half the screen, then doubled), and clicks land where things are drawn: the P3 row, clicked at its doubled
     * spot, opens P3. Back off: normal size again.
     */
    private void menuSizeInMenu(ClientGameTestContext ctx, int scale) {
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.menuSizeOn = true;
            FlawzerConfig.INSTANCE.menuSize = 200;
        });
        ctx.setScreen(() -> new FlawzerGui(null));
        ctx.waitTicks(10);
        double ratio = ctx.computeOnClient(mc -> FlawzerGui.lastRatio());
        int guiW = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int guiH = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        int[] win = FlawzerGui.window((int) (guiW / ratio), (int) (guiH / ratio));
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(3);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-15-menu-size-200"));
        // P3 is category 1: its row's middle, in menu pixels, times the drawing scale.
        click(ctx, scale, (win[0] + 40) * ratio, (FlawzerGui.categoryY(win[1], 1) + FlawzerGui.CAT_H / 2.0) * ratio);
        ctx.waitTicks(3);
        int jumpTop = ctx.computeOnClient(mc -> FlawzerGui.rowTop("Jump Rings"));
        // Any percent, not only steps: 137% draws at 1.37.
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.menuSize = 137);
        ctx.setScreen(() -> new FlawzerGui(null));
        ctx.waitTicks(5);
        double odd = ctx.computeOnClient(mc -> FlawzerGui.lastRatio());
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-18-menu-size-137"));
        log("menu size 137% -> drawing scale " + odd);
        check(Math.abs(odd - 1.37) < 1e-9, "Menu size 137% should draw at 1.37, got " + odd);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.menuSizeOn = false);
        ctx.waitTicks(3);
        double backTo = ctx.computeOnClient(mc -> FlawzerGui.lastRatio());
        log("menu size 200% at GUI scale " + scale + ": drawing scale " + ratio + ", window " + win[2] + "x" + win[3]
                + " menu px (" + (int) (win[2] * ratio) + "x" + (int) (win[3] * ratio) + " on screen); clicking P3 at its"
                + " doubled spot showed Jump Rings at " + jumpTop + "; off again -> scale " + backTo);
        check(ratio == 2.0, "Menu size 200% should draw at twice the scale, got " + ratio);
        check(jumpTop >= 0, "a click at the scaled P3 row did not open P3");
        check(backTo == 1.0, "Menu size off should go back to normal: " + backTo);
    }

    /**
     * Ring Sets in the menu, found by searching "ring set": two sets, main (2 rings) and ee2 (2 rings, far below the
     * world so they never fire). Export on ee2 copies only ee2's rings; a click on the ee2 row switches it off (main
     * stays on); Add here makes ee2 the set new rings go into; Import on "Import a set" with a 3-ring ee2 export in the
     * clipboard replaces ee2's rings only, and main is untouched.
     */
    private void ringSetsInMenu(ClientGameTestContext ctx, int scale, int x, int y) {
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.ringSets.clear();
            c.ringSets.add("main");
            c.ringSetsOff.clear();
            c.ringSet = "main";
            c.ringSetsOn = true;
            for (int i = 0; i < 4; i++) {
                JumpRings.Ring r = i % 2 == 0 ? new JumpRings.Ring(i, -500, 0, 2) : JumpRings.Ring.edge(i, -500, 0, 2);
                r.set = i < 2 ? "main" : "ee2";
                c.rings.add(r);
            }
            dev.flawzer.addons.feature.RingSets.sync();
        });
        String mainBefore = ctx.computeOnClient(mc -> setSummary("main"));
        ctx.getInput().typeChars("ring set");
        ctx.waitTicks(5);
        int ee2Top = rowTop(ctx, "Ring set ee2");
        int mainTop = rowTop(ctx, "Ring set main");
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(3);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-16-ring-sets"));

        clickButton(ctx, scale, "Ring set ee2", "Export");
        String export = ctx.computeOnClient(mc -> mc.keyboardHandler.getClipboard());
        com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(export).getAsJsonObject();
        int exported = json.getAsJsonArray("rings").size();
        String exportedName = json.get("name").getAsString();

        // The ee2 row, clicked left of its buttons: switched off.
        click(ctx, scale, x + FlawzerGui.SIDEBAR_W + FlawzerGui.CONTENT_PAD + 30, ee2Top + FlawzerGui.TOGGLE_H / 2.0);
        boolean[] onAfterClick = ctx.computeOnClient(mc -> new boolean[]{
                dev.flawzer.addons.feature.RingSets.isOn("ee2"), dev.flawzer.addons.feature.RingSets.isOn("main"),
                FlawzerConfig.INSTANCE.rings.stream().filter(r -> r.set.equals("ee2"))
                        .noneMatch(dev.flawzer.addons.feature.RingSets::active)});

        clickButton(ctx, scale, "Ring set ee2", "Add here");
        String adding = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.ringSet);
        clickButton(ctx, scale, "Record route", "Start");
        String recording = ctx.computeOnClient(mc -> String.valueOf(dev.flawzer.addons.feature.RouteRecorder.set()));
        clickButton(ctx, scale, "Record route", "Stop");
        boolean stopped = ctx.computeOnClient(mc -> !dev.flawzer.addons.feature.RouteRecorder.recording());

        // A 3-ring ee2 in the clipboard, imported from the top row: only ee2 changes.
        ctx.runOnClient(mc -> mc.keyboardHandler.setClipboard("{\"fsP3Set\":1,\"name\":\"ee2\",\"rings\":["
                + "{\"x\":10,\"y\":-500,\"z\":0,\"radius\":2,\"type\":\"jump\"},"
                + "{\"x\":11,\"y\":-500,\"z\":0,\"radius\":2,\"type\":\"edge\"},"
                + "{\"x\":12,\"y\":-500,\"z\":0,\"radius\":1,\"type\":\"bonzo\",\"yaw\":0,\"pitch\":80}]}"));
        clickButton(ctx, scale, "Import a set", "Import");
        String ee2After = ctx.computeOnClient(mc -> setSummary("ee2"));
        String mainAfter = ctx.computeOnClient(mc -> setSummary("main"));
        boolean ee2OnAgain = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.RingSets.isOn("ee2"));

        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.ringSets.clear();
            c.ringSets.add("main");
            c.ringSetsOff.clear();
            c.ringSet = "main";
        });
        log("ring sets in the menu: main at " + mainTop + ", ee2 at " + ee2Top + "; Export on ee2 -> " + exported
                + " ring(s) named " + exportedName + "; clicking the ee2 row -> ee2 on " + onAfterClick[0] + ", main on "
                + onAfterClick[1] + ", ee2 rings inactive " + onAfterClick[2] + "; Add here -> adding to " + adding + "; Record route Start -> recording into " + recording
                + ", Stop -> stopped " + stopped
                + "; Import a set (3-ring ee2) -> ee2 [" + ee2After + "], main unchanged " + mainAfter.equals(mainBefore)
                + ", ee2 on again " + ee2OnAgain);
        check(exported == 2 && exportedName.equals("ee2") && !export.contains("\"set\""),
                "Export on ee2 should copy just its 2 rings: " + export);
        check(!onAfterClick[0] && onAfterClick[1] && onAfterClick[2], "clicking the ee2 row should switch only ee2 off");
        check(adding.equals("ee2"), "Add here on ee2 should make new rings go into ee2, not " + adding);
        check(recording.equals("ee2") && stopped, "Record route Start should record into ee2 (" + recording
                + ") and Stop should stop it (" + stopped + ")");
        check(ee2After.split(";").length == 3 && ee2After.contains("bonzo"), "Import did not replace ee2 with the 3 rings: "
                + ee2After);
        check(mainAfter.equals(mainBefore) && !mainBefore.isEmpty(), "importing ee2 changed main: " + mainBefore + " -> "
                + mainAfter);
        check(ee2OnAgain, "an imported set should be switched on");
    }

    /** Clicks the middle of a small button on a menu row, where the last frame drew it. */
    private static void clickButton(ClientGameTestContext ctx, int scale, String row, String label) {
        int[] box = ctx.computeOnClient(mc -> FlawzerGui.buttonBox(row, label));
        check(box != null, "premise: the menu did not draw the " + label + " button on " + row);
        click(ctx, scale, (box[0] + box[2]) / 2.0, (box[1] + box[3]) / 2.0);
        ctx.waitTicks(3);
    }

    /**
     * The ring set manager (Ring Sets > Manage sets > Open), all with the real mouse and keyboard: New, typing "ee3" and
     * Enter makes an empty set; Rename on "aa" (1 ring, far below the world), backspace twice, "bb", Enter renames it,
     * its ring and its place in the list with it; Disable then Enable switches bb off and on; Delete, then "Sure?
     * Delete", removes ee3; a name that is taken keeps the box open; Escape closes the box, not the window.
     */
    private void ringSetManagerInMenu(ClientGameTestContext ctx, int scale) {
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.ringSets.clear();
            c.ringSets.add("main");
            c.ringSets.add("aa");
            c.ringSetsOff.clear();
            c.ringSet = "main";
            c.ringSetsOn = true;
            JumpRings.Ring r = new JumpRings.Ring(0, -100, 0, 1.0);
            r.set = "aa";
            c.rings.add(r);
            FlawzerConfig.save();
        });
        ctx.setScreen(() -> FlawzerGui.ringSetManager(null));
        ctx.waitTicks(15);
        StringBuilder out = new StringBuilder();
        java.util.function.Supplier<String> sets = () -> ctx.computeOnClient(mc ->
                FlawzerConfig.INSTANCE.ringSets + " off" + FlawzerConfig.INSTANCE.ringSetsOff);
        java.util.function.Supplier<String> box = () -> ctx.computeOnClient(mc ->
                mc.gui.screen() instanceof FlawzerGui gui ? gui.nameBoxForTest() : "no menu");

        clickButton(ctx, scale, "New set", "New");
        ctx.getInput().typeChars("ee3");
        ctx.waitTicks(2);
        out.append("new box ").append(box.get());
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
        ctx.waitTicks(3);
        out.append(" | made ").append(sets.get());

        clickButton(ctx, scale, "Manage aa", "Rename");
        out.append(" | rename box ").append(box.get());
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE);
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE);
        ctx.getInput().typeChars("bb");
        ctx.waitTicks(2);
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
        ctx.waitTicks(3);
        String ringSet = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.get(0).set);
        out.append(" | renamed ").append(sets.get()).append(" ring in ").append(ringSet);

        clickButton(ctx, scale, "Manage bb", "Disable");
        out.append(" | disabled ").append(sets.get());
        clickButton(ctx, scale, "Manage bb", "Enable");
        out.append(" | enabled ").append(sets.get());

        clickButton(ctx, scale, "Manage ee3", "Delete");
        out.append(" | one click ").append(sets.get());
        clickButton(ctx, scale, "Manage ee3", "Sure? Delete");
        out.append(" | deleted ").append(sets.get());

        clickButton(ctx, scale, "New set", "New");
        ctx.getInput().typeChars("bb");
        ctx.waitTicks(2);
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
        ctx.waitTicks(3);
        out.append(" | taken: box ").append(box.get());
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(3);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-20-ring-set-manager"));
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        out.append(" | escape: box \"").append(box.get()).append("\"");
        String result = out.toString();
        log("ring set manager: " + result);
        check(result.equals("new box new:ee3 | made [main, aa, ee3] off[] | rename box aa:aa | renamed [main, bb, ee3] off[]"
                + " ring in bb | disabled [main, bb, ee3] off[bb] | enabled [main, bb, ee3] off[] | one click [main, bb, ee3]"
                + " off[] | deleted [main, bb] off[] | taken: box new:bb | escape: box \"\""),
                "the ring set manager should add, rename, disable, enable and delete sets: " + result);
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.ringSets.clear();
            c.ringSets.add("main");
            c.ringSetsOff.clear();
            c.ringSet = "main";
            FlawzerConfig.save();
        });
        ctx.setScreen(() -> new FlawzerGui(null));
        ctx.waitTicks(10);
    }

    /** The rings of one set, as "type x y z radius; ...". */
    private static String setSummary(String set) {
        StringBuilder out = new StringBuilder();
        for (JumpRings.Ring r : FlawzerConfig.INSTANCE.rings) {
            if (r.set.equals(set)) {
                out.append(String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.1f; ", r.type, r.x, r.y, r.z, r.radius));
            }
        }
        return out.toString().trim();
    }

    /** Whether "Range" (Dungeon Breaker's, above Superboom's), Swap delay and Swap back delay were drawn: top or "-". */
    private static String shownRows(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            int sb = FlawzerGui.rowTop("Superboom");
            int range = FlawzerGui.rowTop("Range");
            // Superboom has a Range of its own, below its header; only the Dungeon Breaker's is above it.
            String r = range >= 0 && range < sb ? String.valueOf(range) : "-";
            int delay = FlawzerGui.rowTop("Swap delay");
            int back = FlawzerGui.rowTop("Swap back delay");
            return "Range " + r + ", Swap delay " + (delay < 0 ? "-" : delay) + ", Swap back delay " + (back < 0 ? "-" : back);
        });
    }

    private void foldInMenu(ClientGameTestContext ctx, int scale, int x, int y, int w, int h) {
        clickCategory(ctx, scale, x, y, 0);
        clickCategory(ctx, scale, x, y, 2);
        double cardX = x + FlawzerGui.SIDEBAR_W + FlawzerGui.CONTENT_PAD + 40;
        double headerY = rowTop(ctx, "Tracer to Last Mobs") + 10;
        rightClick(ctx, scale, cardX, headerY);
        boolean folded = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.collapsedFeatures.contains("Tracer to Last Mobs"));
        boolean stillOn = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.starMobHighlighter);
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-8-card-folded"));
        rightClick(ctx, scale, cardX, headerY);
        boolean unfolded = ctx.computeOnClient(mc -> !FlawzerConfig.INSTANCE.collapsedFeatures.contains("Tracer to Last Mobs"));
        log("right-click fold: folded " + folded + ", feature still on " + stillOn + ", unfolded again " + unfolded);
        check(folded && unfolded, "right-click did not fold and unfold the card (folded " + folded + ", unfolded " + unfolded + ")");
        check(stillOn, "right-clicking the card switched the feature off");
        tooltipInMenu(ctx);
    }

    /**
     * Long descriptions: in a smaller game window (1050x720, GUI scale 3) the menu is narrower, so the Tracer when left
     * description is cut off with "…"; with the mouse on its row the whole text pops out. Then back to the old size.
     */
    private void tooltipInMenu(ClientGameTestContext ctx) {
        int oldScale = ctx.computeOnClient(mc -> mc.options.guiScale().get());
        int oldW = ctx.computeOnClient(mc -> mc.getWindow().getWidth());
        int oldH = ctx.computeOnClient(mc -> mc.getWindow().getHeight());
        ctx.runOnClient(mc -> mc.options.guiScale().set(3));
        ctx.getInput().resizeWindow(1050, 720);
        ctx.waitTicks(5);
        int scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int rowX = ctx.computeOnClient(mc -> FlawzerGui.window(mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight())[0]) + FlawzerGui.SIDEBAR_W + FlawzerGui.CONTENT_PAD + 40;
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(3);
        String away = ctx.computeOnClient(mc -> FlawzerGui.shownTooltip());
        ctx.getInput().setCursorPos(rowX * scale, (rowTop(ctx, "Tracer when left") + 18) * scale);
        ctx.waitTicks(5);
        String shown = ctx.computeOnClient(mc -> FlawzerGui.shownTooltip());
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-9-long-description-tooltip"));
        ctx.runOnClient(mc -> mc.options.guiScale().set(oldScale));
        ctx.getInput().resizeWindow(oldW, oldH);
        ctx.waitTicks(5);
        log("tooltip in a 1050x720 window, gui scale " + scale + ": mouse away " + away + ", on Tracer when left: " + shown);
        check(away == null && shown != null && shown.startsWith("Tracers turn on when this many star mobs"),
                "the long description did not pop out on hover (away " + away + ", on the row " + shown + ")");
    }

    private static void rightClick(ClientGameTestContext ctx, int scale, double guiX, double guiY) {
        ctx.getInput().setCursorPos(guiX * scale, guiY * scale);
        ctx.waitTick();
        ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(2);
    }

    private static int channel(int rgb, int shift) {
        return rgb >> shift & 0xFF;
    }

    private static void click(ClientGameTestContext ctx, int scale, double guiX, double guiY) {
        ctx.getInput().setCursorPos(guiX * scale, guiY * scale);
        ctx.waitTick();
        ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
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
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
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
        command(ctx, "fs p3 export");
        String p3Export = ctx.computeOnClient(mc -> mc.keyboardHandler.getClipboard());
        String ringsBefore = ringsSummary(ctx);
        command(ctx, "fs p3 clear");
        int left = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.size());
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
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

        // P3 export / import: the cleared rings come back exactly; a bad string changes nothing.
        ctx.runOnClient(mc -> mc.keyboardHandler.setClipboard(p3Export));
        command(ctx, "fs p3 import");
        String ringsAfter = ringsSummary(ctx);
        command(ctx, "fs p3 import this is not json");
        String afterBad = ringsSummary(ctx);
        log("p3 export/import: " + p3Export.length() + " chars; rings before clear [" + ringsBefore + "], after import ["
                + ringsAfter + "], after a bad import [" + afterBad + "]");
        check(!ringsBefore.isEmpty() && ringsBefore.equals(ringsAfter) && ringsAfter.equals(afterBad),
                "/fs p3 import did not bring back the exported rings, or a bad import changed them");

        // /fs ring undo: takes back a clear, a remove and an add, each to the rings exactly as they were.
        command(ctx, "fs p3 clear");
        int clearedTo = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.size());
        command(ctx, "fs ring undo");
        String undoClear = ringsSummary(ctx);
        command(ctx, "fs ring remove");
        int removedTo = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.size());
        command(ctx, "fs ring undo");
        String undoRemove = ringsSummary(ctx);
        command(ctx, "fs ring add 2");
        int addedTo = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.rings.size());
        command(ctx, "fs p3 undo");
        String undoAdd = ringsSummary(ctx);
        int n = ringsAfter.split(";").length;
        log("ring undo: " + n + " rings; clear -> " + clearedTo + ", undo -> same " + undoClear.equals(ringsAfter)
                + "; remove -> " + removedTo + ", undo -> same " + undoRemove.equals(ringsAfter) + "; add -> " + addedTo
                + ", /fs p3 undo -> same " + undoAdd.equals(ringsAfter));
        check(clearedTo == 0 && removedTo == n - 1 && addedTo == n + 1, "premise: clear, remove and add did not change the rings");
        check(undoClear.equals(ringsAfter) && undoRemove.equals(ringsAfter) && undoAdd.equals(ringsAfter),
                "/fs ring undo did not put the rings back exactly");
        ringSetsInWorld(ctx, world);
        command(ctx, "fs p3 clear");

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
        // A part of a room counts as seen after 2 s in range (the server sends its mobs over a moment).
        ctx.waitTicks(45);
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
        tracerFollowsInWorld(ctx, s);
        everyVisualAtOnce(ctx);
        unseenAndUnloadedMobs(ctx, world, s);
        reenterFarAndMiniBoss(ctx, world, s);
        lateMobsDoorwayAndBossAlone(ctx, world, s);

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

    /**
     * A starred mob on the move: m1 and its name tag go 0.25 blocks east every tick for 16 ticks. The tracers are drawn
     * every frame, and the line to m1 ends on the mob as it is drawn (between its last two positions, so within a step
     * of where it is now) the whole way, 4 blocks along.
     */
    private void tracerFollowsInWorld(ClientGameTestContext ctx, TestServerContext s) {
        int m1 = ctx.computeOnClient(mc -> {
            for (int id : targetIds()) {
                Entity e = mc.level.getEntity(id);
                if (e != null && Math.abs(e.getX() + 127.5) < 0.1 && Math.abs(e.getZ() + 125.5) < 0.1) {
                    return id;
                }
            }
            return -1;
        });
        check(m1 >= 0, "premise: no tracer to m1");
        long frames0 = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.framesDrawn());
        double startX = ctx.computeOnClient(mc -> mc.level.getEntity(m1).getX());
        double firstEnd = Double.NaN;
        double lastEnd = Double.NaN;
        double worst = 0;
        int samples = 0;
        for (int t = 0; t < 16; t++) {
            // Relative to each entity (a bare tp from the console is relative to the console).
            s.runCommand("execute as @e[tag=m1] at @s run tp @s ~0.25 ~ ~");
            s.runCommand("execute as @e[tag=m1s] at @s run tp @s ~0.25 ~ ~");
            ctx.waitTick();
            double[] at = ctx.computeOnClient(mc -> {
                Vec3 end = dev.flawzer.addons.feature.visuals.StarMobHighlighter.lastEnds().get(m1);
                Entity e = mc.level.getEntity(m1);
                return end == null || e == null ? null : new double[]{end.x, end.z, e.getX(), e.getZ()};
            });
            if (at == null) {
                continue;
            }
            samples++;
            if (Double.isNaN(firstEnd)) {
                firstEnd = at[0];
            }
            lastEnd = at[0];
            worst = Math.max(worst, Math.hypot(at[0] - at[2], at[1] - at[3]));
        }
        ctx.waitTicks(5);
        long frames = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.framesDrawn()) - frames0;
        double endX = ctx.computeOnClient(mc -> mc.level.getEntity(m1).getX());
        log(String.format(Locale.ROOT, "tracer on a moving mob: m1 went %.2f blocks; %d frames drew tracers in 21 ticks;"
                + " %d samples, the line end moved %.2f blocks and was at most %.2f blocks from the mob", endX - startX,
                frames, samples, lastEnd - firstEnd, worst));
        check(endX - startX > 3.5, "premise: m1 did not move (" + (endX - startX) + " blocks)");
        check(frames >= 21 && samples >= 14, "tracers not drawn every frame: " + frames + " frames, " + samples + " samples");
        check(lastEnd - firstEnd > 3.0 && worst <= 0.4, "the tracer did not follow the moving mob: end moved "
                + (lastEnd - firstEnd) + ", up to " + worst + " blocks off it");
    }

    /**
     * Every visual setting on at once and every action off, in the star mob room: tracers (Depth check on, Health
     * colours off), ring lines, Dungeon Breaker highlights, terminal hitboxes and relic spawn boxes. Only idle traffic
     * may go out while they draw.
     */
    private void everyVisualAtOnce(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            // Every action off.
            c.leverTriggerbot = false;
            c.cauldronTriggerbot = false;
            c.terminalTriggerbot = false;
            c.dungeonBreakerTriggerbot = false;
            c.dungeonBreakerAutoSwap = false;
            c.superboom = false;
            c.jumpRings = false;
            c.edgeRings = false;
            c.autoBonzo = false;
            c.bonzoRings = false;
            // Every visual on, with something of each to draw where it can be.
            c.starMobHighlighter = true;
            c.starDepthCheck = true;
            c.starHealthColors = false;
            c.showRings = true;
            c.rings.clear();
            c.rings.add(new JumpRings.Ring(mc.player.getX(), mc.player.getY(), mc.player.getZ() - 2, 1.5));
            c.rings.add(JumpRings.Ring.edge(mc.player.getX() + 3, mc.player.getY(), mc.player.getZ() - 2, 1.0));
            c.dungeonBreaker = true;
            c.dungeonBreakerHighlight = true;
            c.dungeonBreakerBlocks.clear();
            dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block b = new dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block();
            b.x = mc.player.getBlockX();
            b.y = mc.player.getBlockY() - 1;
            b.z = mc.player.getBlockZ() - 3;
            b.color = 0x55FFFF;
            b.swap = true;
            c.dungeonBreakerBlocks.add(b);
            c.terminals = true;
            c.terminalShowHitbox = true;
            c.relics = true;
            c.relicRenderSpawnBox = true;
        });
        ctx.waitTicks(5);
        long frames0 = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.framesDrawn());
        int traced = tracerCount(ctx);
        frame(ctx, "sim-62-every-visual-at-once");
        visualsOnly(ctx, "every visual setting at once (tracers with depth check, rings, highlights, hitboxes, relic"
                + " boxes), every action off", 60);
        long frames = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.framesDrawn()) - frames0;
        log("every visual at once: " + traced + " tracers, drawn in " + frames + " frames while traced");
        check(traced == 3 && frames >= 60, "premise: the tracers were not drawing (" + traced + " targets, " + frames
                + " frames)");
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.rings.clear();
            c.showRings = false;
            c.dungeonBreakerBlocks.clear();
            c.dungeonBreaker = false;
            c.terminals = false;
            c.relics = false;
            c.starDepthCheck = false;
            c.starHealthColors = true;
        });
    }

    /**
     * Mobs the client cannot see still count. A fresh 2-cell room (x -136..-74, z -200..-170, the gap filled), three
     * starred mobs in its west cell:
     * standing at the west edge, the east cell has not been in range, so no tracers (a mob could be there unloaded); in
     * the east cell, the whole room seen: 3 tracers. A 4th mob: none. That 4th unloads on the client while alive (as
     * when it leaves the server's range): it still counts, still none. A mob killed far away dies (not an unload): 2
     * loaded + 1 unloaded, tracers to the 2. Walking up to the unloaded one's spot drops it: 2 left, 2 tracers.
     */
    private void unseenAndUnloadedMobs(ClientGameTestContext ctx, TestSingleplayerContext world, TestServerContext s) {
        s.runCommand("fill -136 100 -200 -74 100 -170 minecraft:polished_andesite");
        s.runCommand("fill -136 101 -200 -74 106 -170 minecraft:air");
        ctx.runOnClient(mc -> {
            // A known server range for this case (the learned one is checked in reenterFarAndMiniBoss).
            dev.flawzer.addons.feature.visuals.StarMobHighlighter.rangeOverrideForTests(32);
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.starMobHighlighter = true;
            c.starTracerAt = 3;
            c.starDepthCheck = false;
        });
        // The middle of the west cell: all of it in range, the east cell not.
        arrive(ctx, world, -120.5, 101, -185.5, 90, 10);
        String[][] mobs = {{"n1", "-128.5", "-195.5"}, {"n2", "-124.5", "-178.5"}, {"n3", "-116.5", "-190.5"}};
        for (String[] m : mobs) {
            spawnStarred(s, m[0], m[1], m[2], "✯ Zombie Commander 1M/1M❤");
        }
        ctx.waitTicks(10);
        // A part of a room counts as seen after 2 s in range (the server sends its mobs over a moment).
        ctx.waitTicks(45);
        int[] westEdge = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int fromWest = tracerCount(ctx);
        arrive(ctx, world, -88.5, 101, -185.5, 90, 10);
        ctx.waitTicks(5);
        // A part of a room counts as seen after 2 s in range (the server sends its mobs over a moment).
        ctx.waitTicks(45);
        int[] eastCell = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int whole = tracerCount(ctx);

        spawnStarred(s, "n4", "-131.5", "-174.5", "✯ Zombie Commander 1M/1M❤");
        ctx.waitTicks(10);
        int four = tracerCount(ctx);
        // n4 unloads on the client while alive: the server stops sending a mob that is out of its range this way.
        // (Tags are not sent to the client: found by where they stand.)
        boolean removed = ctx.computeOnClient(mc -> {
            int n = 0;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (Math.abs(e.getX() + 131.5) < 0.1 && Math.abs(e.getZ() + 174.5) < 0.1) {
                    n++;
                }
            }
            return n == 2;
        });
        ctx.runOnClient(mc -> {
            List<Entity> gone = new java.util.ArrayList<>();
            for (Entity e : mc.level.entitiesForRendering()) {
                if (Math.abs(e.getX() + 131.5) < 0.1 && Math.abs(e.getZ() + 174.5) < 0.1) {
                    gone.add(e);
                }
            }
            for (Entity e : gone) {
                mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
            }
        });
        ctx.waitTicks(5);
        int[] afterUnload = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int unloadedTracers = tracerCount(ctx);
        // n1 killed while you are far from it: a death, so it stops counting.
        s.runCommand("kill @e[tag=n1]");
        s.runCommand("kill @e[tag=n1s]");
        ctx.waitTicks(30);
        int[] afterKill = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int killedTracers = tracerCount(ctx);
        // Up to where n4 was: if it were alive it would be loaded again; it is forgotten.
        arrive(ctx, world, -126.5, 101, -176.5, 90, 10);
        ctx.waitTicks(5);
        int[] nearIt = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int nearTracers = tracerCount(ctx);
        log("unseen and unloaded mobs: west cell (east cell not in range) " + fromWest + " tracers, unseen cells "
                + westEdge[0] + "; in the east cell " + whole + " tracers, unseen " + eastCell[0] + "; 4th mob " + four
                + "; 4th unloaded (it was loaded: " + removed + ") " + unloadedTracers + " tracers, unloaded counted "
                + afterUnload[1] + "; one killed far away " + killedTracers + " tracers, unloaded " + afterKill[1]
                + "; near the unloaded one's spot " + nearTracers + " tracers, unloaded " + nearIt[1]);
        check(westEdge[0] == 1 && fromWest == 0, "tracers while part of the room was never in range: " + fromWest);
        check(eastCell[0] == 0 && whole == 3, "the whole room seen with 3 starred mobs: expected 3 tracers, got " + whole);
        check(four == 0 && removed, "premise: 4 mobs gave tracers, or the 4th was not loaded: " + four + ", " + removed);
        check(afterUnload[1] == 1 && unloadedTracers == 0, "an unloaded (alive) mob stopped counting: " + unloadedTracers
                + " tracers, " + afterUnload[1] + " unloaded counted");
        check(afterKill[1] == 1 && killedTracers == 2, "a killed mob should stop counting (2 loaded + 1 unloaded = 3,"
                + " tracers to 2); got " + killedTracers + " tracers, " + afterKill[1] + " unloaded");
        check(nearIt[1] == 0 && nearTracers == 2, "near the unloaded mob's spot it should be forgotten: " + nearTracers
                + " tracers, " + nearIt[1] + " unloaded");
        s.runCommand("kill @e[tag=n4]");
        s.runCommand("kill @e[tag=n4s]");
    }

    /**
     * Still in the 2-cell room with n2 and n3, the range fixed at 32:
     * leave for the next room and come back to the west cell: the east cell is remembered as seen, so the 2 tracers are
     * back at once. A mini boss starred by its own name (a player-shaped mob with a random UUID, not in the tab list)
     * counts and gets a tracer: 3. A second mini boss with a name stand over it: 4, none. The first one dies: 3 again,
     * one of them the stand's mini boss.
     * Then the learned range: a fresh 2-cell room, three mobs in its east cell; from the west cell, with the range fixed
     * at 32 the east cell is unseen (no tracers); with the range learned from the furthest loaded mob, it is seen from
     * there and the 3 tracers show.
     */
    private void reenterFarAndMiniBoss(ClientGameTestContext ctx, TestSingleplayerContext world, TestServerContext s) {
        arrive(ctx, world, -121.5, 101, -110.5, 180, 15);
        ctx.waitTicks(5);
        arrive(ctx, world, -120.5, 101, -185.5, 90, 10);
        ctx.waitTicks(5);
        int[] back = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int backTracers = tracerCount(ctx);

        // Mini boss 1: starred by its name (team prefix), no stand.
        int boss1 = ctx.computeOnClient(mc -> {
            net.minecraft.client.player.RemotePlayer npc = new net.minecraft.client.player.RemotePlayer(mc.level,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "FsmBossOne"));
            npc.setPos(-110.5, 101, -195.5);
            npc.setId(nextFakeId());
            mc.level.addEntity(npc);
            var board = mc.level.getScoreboard();
            var team = board.addPlayerTeam("fsmboss");
            team.setPlayerPrefix(net.minecraft.network.chat.Component.literal("✯ "));
            board.addPlayerToTeam("FsmBossOne", team);
            return npc.getId();
        });
        ctx.waitTicks(5);
        int withBoss1 = tracerCount(ctx);
        boolean boss1Traced = ctx.computeOnClient(mc -> targetIds().contains(boss1));
        // Mini boss 2: a plain name, a starred name stand over it.
        int boss2 = ctx.computeOnClient(mc -> {
            net.minecraft.client.player.RemotePlayer npc = new net.minecraft.client.player.RemotePlayer(mc.level,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "FsmBossTwo"));
            npc.setPos(-112.5, 101, -176.5);
            npc.setId(nextFakeId());
            mc.level.addEntity(npc);
            return npc.getId();
        });
        s.runCommand("summon minecraft:armor_stand -112.5 103.2 -176.5 {CustomName:\"✯ Lost Adventurer 1M/1M❤\","
                + "CustomNameVisible:1b,Invisible:1b,NoGravity:1b,Marker:1b,Tags:[\"boss2s\"]}");
        ctx.waitTicks(10);
        int withBoss2 = tracerCount(ctx);
        // Mini boss 1 dies (removed while you are close to it: a death, not an unload).
        ctx.runOnClient(mc -> mc.level.removeEntity(boss1, Entity.RemovalReason.KILLED));
        ctx.waitTicks(5);
        int afterBoss1 = tracerCount(ctx);
        boolean boss2Traced = ctx.computeOnClient(mc -> targetIds().contains(boss2));
        log("leave and come back: unseen cells " + back[0] + ", " + backTracers + " tracers; mini boss by name: "
                + withBoss1 + " tracers (it traced " + boss1Traced + "); a 2nd with a name stand: " + withBoss2
                + "; the 1st died: " + afterBoss1 + " (the stand's mini boss traced " + boss2Traced + ")");
        check(back[0] == 0 && backTracers == 2, "coming back into the room: expected it remembered as seen, 2 tracers;"
                + " got unseen " + back[0] + ", " + backTracers + " tracers");
        check(withBoss1 == 3 && boss1Traced, "a starred mini boss (by name) did not count or get a tracer: " + withBoss1);
        check(withBoss2 == 0, "a 2nd starred mini boss (name stand) did not count: " + withBoss2 + " tracers with 4 left");
        check(afterBoss1 == 3 && boss2Traced, "after a mini boss died: expected 3 tracers incl. the stand's mini boss;"
                + " got " + afterBoss1 + ", traced " + boss2Traced);
        ctx.runOnClient(mc -> {
            mc.level.removeEntity(boss2, Entity.RemovalReason.KILLED);
            mc.level.getScoreboard().removePlayerTeam(mc.level.getScoreboard().getPlayerTeam("fsmboss"));
        });
        s.runCommand("kill @e[tag=boss2s]");
        s.runCommand("kill @e[tag=n2]");
        s.runCommand("kill @e[tag=n3]");
        s.runCommand("kill @e[tag=n2s]");
        s.runCommand("kill @e[tag=n3s]");

        // The learned range: a fresh 2-cell room (x -72..-10, z -200..-170), three mobs in its east cell.
        s.runCommand("fill -72 100 -200 -10 100 -170 minecraft:polished_andesite");
        s.runCommand("fill -72 101 -200 -10 106 -170 minecraft:air");
        arrive(ctx, world, -56.5, 101, -185.5, 90, 10);
        String[][] far = {{"f1", "-24.5", "-195.5"}, {"f2", "-18.5", "-180.5"}, {"f3", "-30.5", "-174.5"}};
        for (String[] m : far) {
            spawnStarred(s, m[0], m[1], m[2], "✯ Zombie Commander 1M/1M❤");
        }
        ctx.waitTicks(10);
        // A part of a room counts as seen after 2 s in range (the server sends its mobs over a moment).
        ctx.waitTicks(45);
        int[] fixed32 = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int fixedTracers = tracerCount(ctx);
        ctx.runOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.rangeOverrideForTests(0));
        ctx.waitTicks(5);
        // A part of a room counts as seen after 2 s in range (the server sends its mobs over a moment).
        ctx.waitTicks(45);
        double learned = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.sureRange());
        int[] learnedSeen = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.StarMobHighlighter.unseenAndUnloaded());
        int learnedTracers = tracerCount(ctx);
        log(String.format(java.util.Locale.ROOT, "far in the same room (mobs ~30-38 blocks off, in the other cell):"
                + " range fixed at 32: unseen %d, %d tracers; learned range %.1f: unseen %d, %d tracers", fixed32[0],
                fixedTracers, learned, learnedSeen[0], learnedTracers));
        check(fixed32[0] == 1 && fixedTracers == 0, "premise: with range 32 the east cell should be unseen from the west");
        check(learned >= 51, "premise: the learned range should cover the east cell from here: " + learned);
        check(learnedSeen[0] == 0 && learnedTracers == 3, "with the learned range: expected the whole room seen and 3"
                + " tracers from far; got unseen " + learnedSeen[0] + ", " + learnedTracers);
        for (String[] m : far) {
            s.runCommand("kill @e[tag=" + m[0] + "]");
            s.runCommand("kill @e[tag=" + m[0] + "s]");
        }
        arrive(ctx, world, -121.5, 101, -110.5, 180, 15);
    }

    /**
     * Three more cases.
     * Late mobs: a fresh 1-cell room (x -136..-106, z -168..-138) with 3 starred mobs; walking in, a 4th arrives 15 ticks
     * later (as a room's mobs do while the server sends them). No tracer may show at any tick, not even before the 4th
     * arrives; once it dies, the 3 get tracers.
     * Mini boss alone: those 3 die and a mini boss is the only starred mob left: 1 tracer with Mini boss alone on,
     * none with it off.
     * Doorway: back in the first room (3 tracers), standing in the doorway to the next room: none; back in: 3.
     */
    private void lateMobsDoorwayAndBossAlone(ClientGameTestContext ctx, TestSingleplayerContext world, TestServerContext s) {
        s.runCommand("fill -136 100 -168 -106 100 -138 minecraft:polished_andesite");
        s.runCommand("fill -136 101 -168 -106 106 -138 minecraft:air");
        String[][] late = {{"l1", "-130.5", "-160.5"}, {"l2", "-114.5", "-162.5"}, {"l3", "-126.5", "-144.5"}};
        for (String[] m : late) {
            spawnStarred(s, m[0], m[1], m[2], "✯ Zombie Commander 1M/1M❤");
        }
        arrive(ctx, world, -120.5, 101, -152.5, 90, 10);
        int maxEarly = 0;
        for (int t = 1; t <= 60; t++) {
            if (t == 15) {
                spawnStarred(s, "l4", "-110.5", "-142.5", "✯ Zombie Commander 1M/1M❤");
            }
            ctx.waitTick();
            maxEarly = Math.max(maxEarly, tracerCount(ctx));
        }
        s.runCommand("kill @e[tag=l4]");
        s.runCommand("kill @e[tag=l4s]");
        ctx.waitTicks(30);
        int afterLate = tracerCount(ctx);
        log("late mobs: tracers at any tick while walking in, the 4th arriving 15 ticks late: " + maxEarly
                + "; after the 4th died: " + afterLate);
        check(maxEarly == 0, "tracers showed while the room's mobs were still arriving: " + maxEarly);
        check(afterLate == 3, "after the 4th died: expected 3 tracers, got " + afterLate);

        // Mini boss alone.
        for (String[] m : late) {
            s.runCommand("kill @e[tag=" + m[0] + "]");
            s.runCommand("kill @e[tag=" + m[0] + "s]");
        }
        int boss = ctx.computeOnClient(mc -> {
            net.minecraft.client.player.RemotePlayer npc = new net.minecraft.client.player.RemotePlayer(mc.level,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "FsmBossAlone"));
            npc.setPos(-116.5, 101, -146.5);
            npc.setId(nextFakeId());
            mc.level.addEntity(npc);
            var board = mc.level.getScoreboard();
            var team = board.addPlayerTeam("fsmalone");
            team.setPlayerPrefix(net.minecraft.network.chat.Component.literal("✯ "));
            board.addPlayerToTeam("FsmBossAlone", team);
            FlawzerConfig.INSTANCE.starMiniBossAlone = true;
            return npc.getId();
        });
        ctx.waitTicks(30);
        int aloneOn = tracerCount(ctx);
        boolean bossTraced = ctx.computeOnClient(mc -> targetIds().contains(boss));
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.starMiniBossAlone = false);
        ctx.waitTicks(5);
        int aloneOff = tracerCount(ctx);
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.starMiniBossAlone = true;
            mc.level.removeEntity(boss, Entity.RemovalReason.KILLED);
            mc.level.getScoreboard().removePlayerTeam(mc.level.getScoreboard().getPlayerTeam("fsmalone"));
        });
        log("mini boss alone in its room: Mini boss alone on " + aloneOn + " tracer(s) (to it: " + bossTraced + "), off "
                + aloneOff);
        check(aloneOn == 1 && bossTraced && aloneOff == 0, "Mini boss alone: expected 1 tracer to it when on, none when"
                + " off; got " + aloneOn + " (" + bossTraced + "), " + aloneOff);

        // Doorway between the first room and the next: in neither.
        arrive(ctx, world, -121.5, 101, -110.5, 180, 15);
        ctx.waitTicks(10);
        int inRoom = tracerCount(ctx);
        s.runCommand("setblock -105 100 -121 minecraft:polished_andesite");
        arrive(ctx, world, -104.5, 101, -120.5, 270, 10);
        ctx.waitTicks(10);
        int inDoorway = tracerCount(ctx);
        String standing = ctx.computeOnClient(mc -> mc.player.blockPosition().toShortString());
        arrive(ctx, world, -121.5, 101, -110.5, 180, 15);
        ctx.waitTicks(10);
        int backIn = tracerCount(ctx);
        log("doorway: in the room " + inRoom + " tracers, in the doorway (" + standing + ") " + inDoorway + ", back in "
                + backIn);
        check(inRoom == 3 && standing.startsWith("-105,") && inDoorway == 0 && backIn == 3,
                "tracers should show only inside the room: in " + inRoom + ", doorway " + inDoorway + " at " + standing
                        + ", back " + backIn);
    }

    /** IDs for entities made on the client only (26.3 wants one set before they are added), far from any real one. */
    private static int fakeIds = 9_000_000;

    private static int nextFakeId() {
        return fakeIds++;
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
        String alive = ctx.computeOnClient(mc -> mc.player.isAlive() + " " + (mc.gui.screen() == null ? "no screen" : mc.gui.screen().getClass().getSimpleName())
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
        // Only the marked block itself: the block beside it does nothing, even with Range 1.
        s.runCommand("setblock 104 114 118 minecraft:stone_bricks");
        Vec3 besideMarked = new Vec3(104.0, 114.5, 118.5);
        int besideRange1 = boomAt(ctx, world, away, besideMarked);
        // /fs boom toggle: off, never fired at; on again, it is.
        look(ctx, marked);
        command(ctx, "fs boom toggle");
        boolean toggledOff = ctx.computeOnClient(mc -> !FlawzerConfig.INSTANCE.superboomBlocks.get(0).enabled);
        int markedToggledOff = boomAt(ctx, world, away, marked);
        look(ctx, marked);
        command(ctx, "fs boom toggle");
        int markedToggledOn = boomAt(ctx, world, away, marked);
        log("marked blocks: the block beside one with Range 1 " + besideRange1 + "; /fs boom toggle off (" + toggledOff
                + ") " + markedToggledOff + ", on again " + markedToggledOn);
        check(besideRange1 == 0, "a block beside a marked block was fired at (Range 1)");
        check(toggledOff && markedToggledOff == 0 && markedToggledOn == 1, "/fs boom toggle: off should stop it, on"
                + " should fire again; got " + toggledOff + ", " + markedToggledOff + ", " + markedToggledOn);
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
        // /fs blocks add [color] [on|off]: the last word is this block's auto swap; without it, the swap stays as it was.
        command(ctx, "fs blocks add cyan on");
        String addOn = blockState(ctx, extra);
        command(ctx, "fs blocks add light blue off");
        String addOff = blockState(ctx, extra);
        command(ctx, "fs blocks add on");
        command(ctx, "fs blocks add gold");
        String addKeep = blockState(ctx, extra);
        // /fs block is gone: it changes nothing.
        command(ctx, "fs block add red off");
        String afterOldAlias = blockState(ctx, extra);
        log("/fs blocks add: cyan on -> " + addOn + "; light blue off -> " + addOff + "; on, then gold -> " + addKeep
                + "; /fs block add red off -> " + afterOldAlias);
        check(addOn.equals("00FFFF swap on") && addOff.equals("55CCFF swap off") && addKeep.equals("FFAA00 swap on"),
                "/fs blocks add [color] [on|off] set the wrong colour or auto swap");
        check(afterOldAlias.equals(addKeep), "/fs block still works");

        // /fs blocks edit on a block you did not add: nothing opens.
        BlockPos notAdded = new BlockPos(307, 101, 305);
        look(ctx, Vec3.atCenterOf(notAdded).add(0, 0, -0.5));
        check(crosshairOn(ctx, notAdded), "premise: crosshair is not on " + notAdded.toShortString());
        command(ctx, "fs blocks edit");
        ctx.waitTicks(10);
        boolean openedOnOther = ctx.computeOnClient(mc -> mc.gui.screen() instanceof FlawzerGui);
        log("/fs blocks edit on a block not added: menu opened " + openedOnOther);
        check(!openedOnOther, "/fs blocks edit opened on a block that is not one of yours");
        look(ctx, Vec3.atCenterOf(extra).add(0, 0, -0.5));

        // /fs blocks edit: the small menu for this block. Its card switch turns the block off, the Auto swap row turns
        // the swap off, the pink preset recolours it.
        command(ctx, "fs blocks edit");
        ctx.waitTicks(10);
        boolean editorOpen = ctx.computeOnClient(mc -> mc.gui.screen() instanceof FlawzerGui);
        check(editorOpen, "/fs blocks edit did not open the block menu");
        int scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int[] ew = ctx.computeOnClient(mc -> FlawzerGui.editorWindow(mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight()));
        double cardLeft = ew[0] + FlawzerGui.CONTENT_PAD;
        double cardRight = ew[0] + ew[2] - FlawzerGui.CONTENT_PAD;
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-10-block-editor"));
        String header = "Block " + extra.getX() + " " + extra.getY() + " " + extra.getZ();
        click(ctx, scale, cardLeft + 40, rowTop(ctx, header) + 8);
        click(ctx, scale, cardLeft + 40, rowTop(ctx, "Auto swap") + FlawzerGui.TOGGLE_H / 2.0);
        double tx1 = cardLeft + FlawzerGui.CARD_PAD;
        click(ctx, scale, tx1 + 6 * FlawzerGui.PRESET_STEP + FlawzerGui.PRESET_SIZE / 2.0,
                rowTop(ctx, "Colour") + FlawzerGui.PRESET_Y_FOLDED + FlawzerGui.PRESET_SIZE / 2.0);
        click(ctx, scale, cardLeft + 40, rowTop(ctx, "Through walls") + FlawzerGui.TOGGLE_H / 2.0);
        boolean editorWalls = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerBlocks.stream()
                .filter(b -> b.x == extra.getX() && b.y == extra.getY() && b.z == extra.getZ()).findFirst().orElseThrow().throughWalls);
        log("/fs blocks edit: Through walls row turned it on: " + editorWalls);
        check(editorWalls, "/fs blocks edit: the Through walls row did not turn it on");
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-11-block-editor-changed"));
        String edited = blockState(ctx, extra);
        boolean offNow = ctx.computeOnClient(mc -> !FlawzerConfig.INSTANCE.dungeonBreakerBlocks.stream()
                .filter(b -> b.x == extra.getX() && b.y == extra.getY() && b.z == extra.getZ()).findFirst().orElseThrow().enabled);
        String offColour = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.dungeons.DungeonBreaker.active(extra) == null
                ? "none" : "still active");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
        log("/fs blocks edit: after the switch, Auto swap and the pink preset -> " + edited + ", block off " + offNow
                + ", while off (highlight, triggerbot, swap): " + offColour);
        check(edited.equals("FF55FF swap off") && offNow && offColour.equals("none"),
                "/fs blocks edit did not turn the block off, its swap off and its colour pink");
        command(ctx, "fs blocks add cyan");
        boolean backOn = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerBlocks.stream()
                .anyMatch(b -> b.x == extra.getX() && b.y == extra.getY() && b.z == extra.getZ() && b.enabled));
        check(backOn, "/fs blocks add did not turn the block back on");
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
        // /fs blocks clear removes only your blocks within 10 blocks of you: one added 40 blocks away stays.
        BlockPos far = ctx.computeOnClient(mc -> mc.player.blockPosition().offset(40, 0, 0));
        ctx.runOnClient(mc -> {
            dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block b = new dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block();
            b.x = far.getX();
            b.y = far.getY();
            b.z = far.getZ();
            b.color = 0xFF5555;
            FlawzerConfig.INSTANCE.dungeonBreakerBlocks.add(b);
        });
        command(ctx, "fs blocks clear");
        int afterRadiusClear = highlightCount(ctx);
        String farLeft = highlightColour(ctx, far);
        log("/fs blocks clear with one block 40 blocks away: " + afterRadiusClear + " left (the far one: " + farLeft + ")");
        check(afterRadiusClear == 1 && farLeft.equals("FF5555"), "/fs blocks clear removed a block further than 10 blocks,"
                + " or left a near one: " + afterRadiusClear + " left");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerBlocks.clear());
        command(ctx, "fs blocks import");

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
        highlightThroughWalls(ctx, world);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreaker = false);
        s.runCommand("gamemode creative @p");
    }

    /**
     * Through walls: one pink highlight on a brick behind the wall, out of sight. Off: no pink on screen. The menu's
     * Through walls on: pink shows through the wall. Off again, that block's own Through walls on: it shows too.
     */
    private void highlightThroughWalls(ClientGameTestContext ctx, TestSingleplayerContext world) {
        world.getServer().runCommand("setblock 302 103 307 minecraft:stone_bricks");
        BlockPos hidden = new BlockPos(302, 103, 307);
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.dungeonBreakerTriggerbot = false;
            c.dungeonBreakerHighlight = true;
            c.dungeonBreakerThroughWalls = false;
            c.dungeonBreakerBlocks.clear();
            dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block b = new dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block();
            b.x = hidden.getX();
            b.y = hidden.getY();
            b.z = hidden.getZ();
            b.color = 0xFF55FF;
            c.dungeonBreakerBlocks.add(b);
        });
        look(ctx, Vec3.atCenterOf(hidden));
        String hit = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult h ? h.getBlockPos().toShortString() : "none");
        check(!hit.equals("302, 103, 307") && !hit.equals("none"), "premise: the brick is not behind a wall (crosshair on "
                + hit + ")");
        ctx.waitTicks(3);
        Path off = ctx.takeScreenshot("flawzer-world-20-highlight-behind-wall");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerThroughWalls = true);
        ctx.waitTicks(3);
        Path menuOn = ctx.takeScreenshot("flawzer-world-21-highlight-through-walls");
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.dungeonBreakerThroughWalls = false;
            FlawzerConfig.INSTANCE.dungeonBreakerBlocks.get(0).throughWalls = true;
        });
        ctx.waitTicks(3);
        Path blockOn = ctx.takeScreenshot("flawzer-world-22-highlight-block-through-walls");
        long offPx = pixelsNear(off, 0xFF55FF);
        long menuPx = pixelsNear(menuOn, 0xFF55FF);
        long blockPx = pixelsNear(blockOn, 0xFF55FF);
        log("highlight behind a wall (crosshair on " + hit + "): pink pixels with Through walls off " + offPx
                + ", menu Through walls on " + menuPx + ", only the block's own on " + blockPx);
        check(offPx < 50 && menuPx >= 300 && blockPx >= 300, "Through walls: expected no pink behind the wall when off and"
                + " pink when on; got " + offPx + ", " + menuPx + ", " + blockPx);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerBlocks.clear());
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

    /** Every ring as "type x y z r", for comparing configs. */
    /**
     * Ring sets in the world, with the 4 rings above in "main" (2 jump, 1 bonzo, 1 edge). /fs p3 set ee2 and two rings
     * placed: they go into ee2. /fs p3 export ee2 copies only those 2. /fs p3 use ee2: only ee2 is drawn (no bonzo
     * pixels, as the only bonzo ring is in main) and the main rings do nothing. Importing a 1-ring ee2 with /fs p3 import
     * replaces only ee2; main is exactly as it was. /fs p3 on main, then /fs p3 delete ee2 leaves just main.
     */
    private void ringSetsInWorld(ClientGameTestContext ctx, TestSingleplayerContext world) {
        String mainBefore = ctx.computeOnClient(mc -> setSummary("main"));
        command(ctx, "fs p3 set ee2");
        arrive(ctx, world, 208.5, 101, 214.5, 0, 0);
        command(ctx, "fs ring add 2");
        arrive(ctx, world, 192.5, 101, 214.5, 0, 0);
        command(ctx, "fs ring edge 1.5");
        arrive(ctx, world, 200.5, 101, 196.5, 0, 20);
        String ee2 = ctx.computeOnClient(mc -> setSummary("ee2"));
        command(ctx, "fs p3 export ee2");
        String export = ctx.computeOnClient(mc -> mc.keyboardHandler.getClipboard());
        int exported = com.google.gson.JsonParser.parseString(export).getAsJsonObject().getAsJsonArray("rings").size();

        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        ctx.waitTicks(3);
        Path both = ctx.takeScreenshot("flawzer-world-16-ring-sets-all");
        command(ctx, "fs p3 use ee2");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        ctx.waitTicks(3);
        Path ee2Only = ctx.takeScreenshot("flawzer-world-17-ring-set-ee2-only");
        int activeMain = ctx.computeOnClient(mc -> (int) FlawzerConfig.INSTANCE.rings.stream()
                .filter(r -> r.set.equals("main") && dev.flawzer.addons.feature.RingSets.active(r)).count());

        command(ctx, "fs p3 import {\"fsP3Set\":1,\"name\":\"ee2\",\"rings\":[{\"x\":200.5,\"y\":101,\"z\":214.5,"
                + "\"radius\":2.5,\"type\":\"jump\"}]}");
        String ee2Imported = ctx.computeOnClient(mc -> setSummary("ee2"));
        String mainAfterImport = ctx.computeOnClient(mc -> setSummary("main"));
        command(ctx, "fs p3 on main");
        command(ctx, "fs p3 delete ee2");
        String left = ringsSummary(ctx);
        String sets = ctx.computeOnClient(mc -> String.join(",", dev.flawzer.addons.feature.RingSets.names()));

        // The jump colour as it is now (the ring test above recoloured it).
        int jumpColour = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.jumpRingColor);
        long[] bothPx = {pixelsNear(both, jumpColour), pixelsNear(both, 0xFFAA00), pixelsNear(both, 0x55FF55)};
        long[] onlyPx = {pixelsNear(ee2Only, jumpColour), pixelsNear(ee2Only, 0xFFAA00), pixelsNear(ee2Only, 0x55FF55)};
        log("ring sets in the world: ee2 placed [" + ee2 + "]; export ee2 -> " + exported + " ring(s); jump/bonzo/edge"
                + " pixels with every set on " + bothPx[0] + "/" + bothPx[1] + "/" + bothPx[2] + ", using only ee2 "
                + onlyPx[0] + "/" + onlyPx[1] + "/" + onlyPx[2] + " (" + activeMain + " main ring(s) active); importing a"
                + " 1-ring ee2 -> ee2 [" + ee2Imported + "], main unchanged " + mainAfterImport.equals(mainBefore)
                + "; after deleting ee2: sets " + sets + ", rings same as before " + left.equals(mainBefore));
        check(ee2.split(";").length == 2 && ee2.contains("jump") && ee2.contains("edge"),
                "the 2 rings placed after /fs p3 set ee2 did not go into ee2: " + ee2);
        check(exported == 2, "/fs p3 export ee2 should copy only its 2 rings, got " + exported);
        check(bothPx[1] >= 100 && onlyPx[1] < 20 && onlyPx[0] >= 100 && onlyPx[2] >= 100 && activeMain == 0,
                "/fs p3 use ee2 should show only ee2 (no bonzo ring) and leave main inactive");
        check(ee2Imported.split(";").length == 1 && ee2Imported.contains("2.5") && mainAfterImport.equals(mainBefore),
                "importing ee2 should replace only ee2: ee2 [" + ee2Imported + "], main changed "
                        + !mainAfterImport.equals(mainBefore));
        check(left.equals(mainBefore) && sets.equals("main"), "deleting ee2 should leave just main: " + sets + " / " + left);
    }

    private static String ringsSummary(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (JumpRings.Ring r : FlawzerConfig.INSTANCE.rings) {
                out.append(String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.1f; ", r.type, r.x, r.y, r.z, r.radius));
            }
            return out.toString().trim();
        });
    }

    /** The highlighted block at {@code pos} as "RRGGBB swap on|off", or "none". */
    private static String blockState(ClientGameTestContext ctx, BlockPos pos) {
        return ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.dungeonBreakerBlocks.stream()
                .filter(b -> b.x == pos.getX() && b.y == pos.getY() && b.z == pos.getZ())
                .map(b -> String.format(Locale.ROOT, "%06X swap %s", b.color, b.swap ? "on" : "off"))
                .findFirst().orElse("none"));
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

    /**
     * Packet Safety HUD. With only the HUD on, the client sends idle traffic only (it only counts). Then, in this
     * singleplayer world, a slot change and an item use in one tick, done by the test (not by FSM): the HUD counts a
     * 0-tick swap, says it was yours, and the red warning is on screen. The same with FSM marked as acting: it says FSM.
     * Off: nothing drawn. Hide when quiet: nothing shown once 10 s pass with nothing sent.
     */
    private void packetHud(ClientGameTestContext ctx, TestSingleplayerContext world) {
        arrive(ctx, world, 106.5, 124, 111.5, 0, 0);
        ctx.runOnClient(mc -> {
            allOff();
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.packetHud = true;
            c.packetHudHideQuiet = false;
            c.packetHudX = 4;
            c.packetHudY = 40;
            mc.gui.hud.getChat().clearMessages(false);
        });
        ctx.waitTicks(3);
        visualsOnly(ctx, "Packet Safety HUD, nothing else of the mod on", 40);
        Path calm = ctx.takeScreenshot("flawzer-world-40-packet-hud");
        String calmLines = ctx.computeOnClient(mc -> String.join(" | ",
                dev.flawzer.addons.feature.visuals.PacketHud.lines(System.currentTimeMillis())));
        int[] before = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.PacketHud.zeroTickCounts());

        // Yours: a swap and a use in one tick.
        ctx.runOnClient(mc -> {
            var inv = mc.player.getInventory();
            inv.setSelectedSlot((inv.getSelectedSlot() + 1) % 9);
            mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
        });
        ctx.waitTicks(3);
        int[] afterYours = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.PacketHud.zeroTickCounts());
        String yoursLines = ctx.computeOnClient(mc -> String.join(" | ",
                dev.flawzer.addons.feature.visuals.PacketHud.lines(System.currentTimeMillis())));
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        Path warned = ctx.takeScreenshot("flawzer-world-41-packet-hud-0-tick");

        // The same with FSM acting in that tick.
        ctx.runOnClient(mc -> {
            dev.flawzer.addons.util.FsmActions.mark();
            var inv = mc.player.getInventory();
            inv.setSelectedSlot((inv.getSelectedSlot() + 1) % 9);
            mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
        });
        ctx.waitTicks(3);
        int[] afterFsm = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.visuals.PacketHud.zeroTickCounts());
        String fsmLines = ctx.computeOnClient(mc -> String.join(" | ",
                dev.flawzer.addons.feature.visuals.PacketHud.lines(System.currentTimeMillis())));

        // Hide when quiet: 11 s on, with nothing sent since, it shows nothing.
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.packetHudHideQuiet = true);
        int quietLines = ctx.computeOnClient(mc ->
                dev.flawzer.addons.feature.visuals.PacketHud.lines(System.currentTimeMillis() + 11_000).length);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.packetHud = false);
        ctx.waitTicks(3);
        Path off = ctx.takeScreenshot("flawzer-world-42-packet-hud-off");

        long calmRed = pixelsNear(calm, 0xFF5555);
        long warnRed = pixelsNear(warned, 0xFF5555);
        long offRed = pixelsNear(off, 0xFF5555);
        long calmGreen = pixelsNear(calm, 0x55FF55);
        long offGreen = pixelsNear(off, 0x55FF55);
        log("packet HUD: idle [" + calmLines + "]; your swap+use in one tick -> 0-tick counts " + java.util.Arrays.toString(before)
                + " -> " + java.util.Arrays.toString(afterYours) + " [" + yoursLines + "]; with FSM acting -> "
                + java.util.Arrays.toString(afterFsm) + " [" + fsmLines + "]; hide when quiet after 11 s -> " + quietLines
                + " line(s); red pixels idle " + calmRed + ", warning " + warnRed + ", off " + offRed + "; green idle "
                + calmGreen + ", off " + offGreen);
        check(calmLines.contains("No 0-tick swaps") && calmGreen >= 30, "the idle HUD should say No 0-tick swaps, in green");
        check(afterYours[0] == before[0] + 1 && afterYours[1] == before[1] && yoursLines.contains("(you)"),
                "a swap and a use in one tick should count as your 0-tick swap");
        check(warnRed >= 30 && calmRed < 10, "the 0-tick warning should be on screen in red: " + warnRed);
        check(afterFsm[0] == afterYours[0] + 1 && afterFsm[1] == afterYours[1] + 1 && fsmLines.contains("(FSM)"),
                "with FSM acting, the 0-tick swap should be FSM's");
        check(quietLines == 0, "Hide when quiet should hide the HUD after 10 s with nothing sent");
        check(offRed < 10 && offGreen < 10, "the HUD should not be drawn when off");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.packetHudHideQuiet = true);
    }

    /** Formatting codes taken out. */
    private static String plain(String s) {
        String out = net.minecraft.ChatFormatting.stripFormatting(s);
        return out == null ? "" : out;
    }

    /** Pixels near {@code rgb} inside a GUI-pixel rectangle of the screenshot. */
    private static long pixelsNearIn(Path png, int rgb, int scale, int x0, int y0, int x1, int y1) {
        try {
            BufferedImage img = ImageIO.read(png.toFile());
            long n = 0;
            for (int py = Math.max(0, y0 * scale); py < Math.min(img.getHeight(), y1 * scale); py++) {
                for (int px = Math.max(0, x0 * scale); px < Math.min(img.getWidth(), x1 * scale); px++) {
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

    private static String chatLine(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> plain(String.valueOf(dev.flawzer.addons.feature.misc.CurrentChatDisplay.line())));
    }

    private static String quiverText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> plain(dev.flawzer.addons.feature.misc.Quiver.displayText()));
    }

    /**
     * Misc (from SkyHanni): /flawzer is gone (so /f does not complete to it) and /fs hud exists; the Current Chat
     * Display follows Hypixel's channel lines and party lines, and is drawn only while the chat box is open; the Quiver
     * Display reads the quiver arrow item, the quiver chat lines and a "Quiver" menu, is drawn only with a bow in hand,
     * hides the amount with the Skeleton Master Chestplate; the low quiver notification and the after-run reminder go
     * off; /fs hud moves the display. Each of these, with all of them on, sends idle traffic only.
     */
    private void miscHuds(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        arrive(ctx, world, 106.5, 124, 111.5, 0, 0);
        s.runCommand("gamemode survival @p");
        s.runCommand("clear @p");
        s.runCommand("scoreboard objectives add msb dummy \"SKYBLOCK\"");
        s.runCommand("scoreboard objectives setdisplay sidebar msb");
        s.runCommand("team add msbdungeon");
        s.runCommand("team modify msbdungeon prefix \"The Catacombs (F7)\"");
        s.runCommand("team join msbdungeon cata");
        s.runCommand("scoreboard players set cata msb 1");
        ctx.runOnClient(mc -> {
            allOff();
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.packetHud = false;
            c.currentChatDisplay = true;
            c.currentChat = "";
            c.currentChatX = c.currentChatY = c.quiverX = c.quiverY = Integer.MIN_VALUE;
            c.quiverDisplay = true;
            c.quiverScale = c.currentChatScale = 1.0F;
            c.quiverWhenToShow = "ONLY_BOW_HAND";
            c.lowQuiverNotification = true;
            c.reminderAfterRun = true;
            c.lowQuiverAmount = 100;
            c.quiverAmounts.clear();
            c.quiverArrow = "";
            c.quiverArrowColour = "§f";
            dev.flawzer.addons.feature.misc.Quiver.resetReminderForTests();
            mc.gui.hud.getChat().clearMessages(false);
        });
        ctx.waitTicks(25);
        int scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int guiW = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int guiH = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());

        // Commands: no /flawzer, so typing /f never completes to it; /fs and /fs hud are there.
        String fCommands = ctx.computeOnClient(mc -> String.join(",", mc.player.connection.getCommands().getRoot()
                .getChildren().stream().map(n -> n.getName()).filter(n -> n.startsWith("f")).sorted().toList()));
        boolean hudCommand = ctx.computeOnClient(mc -> {
            var fs = mc.player.connection.getCommands().getRoot().getChild("fs");
            return fs != null && fs.getChild("hud") != null;
        });
        log("commands starting with f: " + fCommands + "; /fs hud " + hudCommand);
        check(!fCommands.contains("flawzer") && fCommands.contains("fs") && hudCommand,
                "/flawzer should be gone and /fs hud there: " + fCommands);

        // Current Chat Display: Hypixel's lines only.
        boolean onSkyblock = ctx.computeOnClient(mc -> dev.flawzer.addons.util.SkyblockState.isOnSkyblock()
                && dev.flawzer.addons.util.SkyblockState.isInDungeon());
        check(onSkyblock, "premise: the SKYBLOCK sidebar with The Catacombs was not seen");
        String unknown = chatLine(ctx);
        s.runCommand("tellraw @a \"You are now in the PARTY channel\"");
        ctx.waitTicks(2);
        String party0 = chatLine(ctx);
        s.runCommand("tellraw @a \"[MVP+] Alice joined the party.\"");
        s.runCommand("tellraw @a \"Party Finder > Bob joined the dungeon group! (Mage Level 30)\"");
        ctx.waitTicks(2);
        String party3 = chatLine(ctx);
        s.runCommand("tellraw @a \"Bob has left the party.\"");
        ctx.waitTicks(2);
        String party2 = chatLine(ctx);
        // /p list, as Hypixel sends it: one message, several lines, the list between ----- rules (you are the leader).
        s.runCommand("tellraw @a \"-----------------------------------------------------\\nParty Members (5)\\n\\n"
                + "Party Leader: [MVP+] Player0 ●\\nParty Moderators: [VIP] Mod1 ●\\n"
                + "Party Members: [MVP] Mem1 ● Mem2 ● Mem3 ●\\n-----------------------------------------------------\"");
        ctx.waitTicks(2);
        String listed = chatLine(ctx);
        String members = ctx.computeOnClient(mc -> dev.flawzer.addons.util.PartyTracker.members().toString());
        log("after /p list: [" + listed + "] " + members);
        check(listed.equals("Chat: Party (5 members)") && members.equals("[Mod1, Mem1, Mem2, Mem3]"),
                "/p list should set the party to its 4 others: " + listed + " " + members);
        s.runCommand("tellraw @a \"You are now in the GUILD channel\"");
        ctx.waitTicks(2);
        String guild = chatLine(ctx);
        s.runCommand("tellraw @a \"Opened a chat conversation with [VIP] Carol for the next 5 minutes. Use /chat a to leave\"");
        ctx.waitTicks(2);
        String priv = chatLine(ctx);
        s.runCommand("tellraw @a \"The conversation you were in expired and you have been moved back to the ALL channel.\"");
        ctx.waitTicks(2);
        String all = chatLine(ctx);
        log("chat display: [" + unknown + "] [" + party0 + "] [" + party3 + "] [" + party2 + "] [" + guild + "] [" + priv
                + "] [" + all + "]");
        check(unknown.equals("null"), "no chat known yet should show nothing: " + unknown);
        check(party0.equals("Chat: Party (NOT IN PARTY)"), "party, alone: " + party0);
        check(party3.equals("Chat: Party (3 members)"), "party with Alice and Bob: " + party3);
        check(party2.equals("Chat: Party (2 members)"), "Bob left: " + party2);
        check(guild.equals("Chat: Guild"), "guild: " + guild);
        check(priv.startsWith("Chat: Carol 4m 5") || priv.startsWith("Chat: Carol 5m 0s"), "private with Carol: " + priv);
        check(all.equals("Chat: All"), "back to all: " + all);

        // Drawn only while the chat box is open; off: not drawn.
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        ctx.waitTicks(50);
        Path chatClosed = ctx.takeScreenshot("flawzer-world-43-chat-closed");
        ctx.setScreen(() -> new net.minecraft.client.gui.screens.ChatScreen("", false));
        ctx.waitTicks(5);
        Path chatOpen = ctx.takeScreenshot("flawzer-world-44-current-chat-display");
        visualsOnly(ctx, "Current Chat Display drawn over the open chat box", 40);
        // Closed: gone straight away (the next frame, not 2 s later).
        ctx.setScreen(() -> null);
        ctx.waitTicks(2);
        Path justClosed = ctx.takeScreenshot("flawzer-world-44b-chat-just-closed");
        long justClosedPx = pixelsNearIn(justClosed, 0x55FF55, scale, 0, guiH - 34, 120, guiH - 18);
        log("chat display green pixels 2 ticks after closing the chat: " + justClosedPx);
        check(justClosedPx < 5, "the chat display should go the moment the chat closes: " + justClosedPx);
        ctx.setScreen(() -> new net.minecraft.client.gui.screens.ChatScreen("", false));
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.currentChatDisplay = false);
        ctx.waitTicks(3);
        Path chatOff = ctx.takeScreenshot("flawzer-world-45-current-chat-display-off");
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.currentChatDisplay = true);
        long[] chatPx = new long[3];
        Path[] chatShots = {chatClosed, chatOpen, chatOff};
        for (int i = 0; i < 3; i++) {
            chatPx[i] = pixelsNearIn(chatShots[i], 0x55FF55, scale, 0, guiH - 34, 120, guiH - 18);
        }
        log("chat display green pixels: closed " + chatPx[0] + ", open " + chatPx[1] + ", open but off " + chatPx[2]);
        check(chatPx[1] >= 20 && chatPx[0] < 5 && chatPx[2] < 5,
                "the chat display should be drawn only with the chat open: " + java.util.Arrays.toString(chatPx));

        // Quiver Display from the quiver arrow item (Hypixel's 9th slot item while a bow is held).
        s.runCommand("item replace entity @p hotbar.0 with minecraft:bow");
        s.runCommand("item replace entity @p hotbar.1 with minecraft:stick");
        s.runCommand("item replace entity @p hotbar.8 with minecraft:arrow[custom_name={text:\"Flint Arrow\",color:\"white\"},"
                + "lore=[\"Arrows Remaining: 1,234\"],custom_data={quiver_arrow:1b}]");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
        ctx.waitTicks(12);
        String fromItem = quiverText(ctx);
        Path stickShot = ctx.takeScreenshot("flawzer-world-46-quiver-stick-in-hand");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.waitTicks(8);
        Path bowShot = ctx.takeScreenshot("flawzer-world-47-quiver-display");
        visualsOnly(ctx, "Quiver Display (bow in hand) and Current Chat Display on", 40);
        int qx = guiW / 2 + 96;
        int qy = guiH - 19;
        long stickAqua = pixelsNearIn(stickShot, 0x55FFFF, scale, qx, qy, qx + 130, qy + 16);
        long bowAqua = pixelsNearIn(bowShot, 0x55FFFF, scale, qx, qy, qx + 130, qy + 16);
        log("quiver from the item: [" + fromItem + "]; aqua pixels by the hotbar: stick " + stickAqua + ", bow " + bowAqua);
        check(fromItem.equals("Flint Arrows 1,234x"), "the quiver arrow item says 1,234 Flint Arrows: " + fromItem);
        check(bowAqua >= 20 && stickAqua < 5, "the quiver display should show with the bow in hand only");

        // Chat lines (the arrow item gone, as when you put the bow away).
        s.runCommand("item replace entity @p hotbar.8 with minecraft:air");
        ctx.waitTicks(6);
        s.runCommand("tellraw @a \"You've added Magma Arrow x50 to your quiver!\"");
        ctx.waitTicks(2);
        String added = quiverText(ctx);
        s.runCommand("tellraw @a [{\"text\":\"You set your selected arrow type to \",\"color\":\"green\"},{\"text\":\"Magma Arrow\","
                + "\"color\":\"blue\"},{\"text\":\"!\",\"color\":\"green\"}]");
        ctx.waitTicks(2);
        String selected = quiverText(ctx);
        String colour = ctx.computeOnClient(mc -> FlawzerConfig.INSTANCE.quiverArrowColour);
        String lowAlert = ctx.computeOnClient(mc -> plain(dev.flawzer.addons.feature.misc.Quiver.lastAlert()));
        s.runCommand("tellraw @a \"Jax forged Magma Arrow x1,000 for 5,000 Coins!\"");
        ctx.waitTicks(2);
        String forged = quiverText(ctx);
        s.runCommand("tellraw @a \"QUIVER! You have run out of Magma Arrows!\"");
        ctx.waitTicks(2);
        String ranOut = quiverText(ctx);
        int plings0 = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.misc.Quiver.plingsPlayed());
        s.runCommand("tellraw @a \"> EXTRA STATS <\"");
        ctx.waitTicks(70);
        String reminder = ctx.computeOnClient(mc -> plain(dev.flawzer.addons.feature.misc.Quiver.lastAlert()));
        int plings = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.misc.Quiver.plingsPlayed()) - plings0;
        s.runCommand("tellraw @a \"Cleared your quiver!\"");
        ctx.waitTicks(2);
        String cleared = quiverText(ctx);
        s.runCommand("item replace entity @p armor.chest with minecraft:leather_chestplate[custom_data={id:\"SKELETON_MASTER_CHESTPLATE\"}]");
        ctx.waitTicks(8);
        String skeleton = quiverText(ctx);
        s.runCommand("item replace entity @p armor.chest with minecraft:air");
        log("quiver chat: added [" + added + "] selected [" + selected + "] colour " + colour.replace('§', '&')
                + " low alert [" + lowAlert + "] forged [" + forged + "] ran out [" + ranOut + "] after run [" + reminder
                + "] with " + plings + " plings; cleared [" + cleared + "] skeleton master [" + skeleton + "]");
        check(added.equals("Flint Arrows 1,234x"), "adding Magma Arrows keeps Flint selected: " + added);
        check(selected.equals("Magma Arrows 50x") && colour.equals("§9"), "selected Magma Arrow (blue): " + selected);
        check(lowAlert.equals("Low on arrows (50 left)"), "50 left is at or below 100: " + lowAlert);
        check(forged.equals("Magma Arrows 1,050x"), "Jax forged 1,000 more: " + forged);
        check(ranOut.equals("Magma Arrows 0x"), "ran out: " + ranOut);
        check(reminder.equals("Low on Magma Arrow!") && plings >= 25, "after-run reminder: " + reminder + ", " + plings + " plings");
        check(cleared.equals("None 0x"), "cleared: " + cleared);
        check(skeleton.equals("None"), "with the Skeleton Master Chestplate the amount is hidden: " + skeleton);

        // A "Quiver" menu: every arrow in it counted.
        s.runCommand("setblock 109 124 111 minecraft:chest{CustomName:\"Quiver\",Items:["
                + "{Slot:0b,id:\"minecraft:arrow\",count:64,components:{\"minecraft:custom_name\":\"Flint Arrow\",\"minecraft:lore\":[\"COMMON ARROW\"]}},"
                + "{Slot:1b,id:\"minecraft:arrow\",count:36,components:{\"minecraft:custom_name\":\"Flint Arrow\",\"minecraft:lore\":[\"COMMON ARROW\"]}},"
                + "{Slot:2b,id:\"minecraft:arrow\",count:10,components:{\"minecraft:custom_name\":\"Magma Arrow\",\"minecraft:lore\":[\"RARE ARROW\"]}}]}");
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            BlockPos chest = new BlockPos(109, 124, 111);
            mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(chest), net.minecraft.core.Direction.WEST, chest, false));
        });
        ctx.waitTicks(15);
        String menu = ctx.computeOnClient(mc -> (mc.gui.screen() == null ? "none" : mc.gui.screen().getTitle().getString())
                + " " + new java.util.TreeMap<>(FlawzerConfig.INSTANCE.quiverAmounts));
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(3);
        log("quiver menu: " + menu);
        check(menu.equals("Quiver {Flint Arrow=100, Magma Arrow=10}"), "the Quiver menu counts 100 Flint and 10 Magma: " + menu);
        s.runCommand("setblock 109 124 111 minecraft:air");

        // /fs hud, with the real mouse: hold left-click on the quiver display and drag it (it moves, nothing resets).
        s.runCommand("tellraw @a \"You set your selected arrow type to Flint Arrow!\"");
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.hudGrid = false;
            FlawzerConfig.INSTANCE.hudGridSize = 10;
        });
        command(ctx, "fs hud");
        ctx.waitTicks(3);
        String editor = ctx.computeOnClient(mc -> mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName());
        int[] quiverAt = ctx.computeOnClient(mc -> dev.flawzer.addons.feature.misc.HudElements.QUIVER.pos(
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()));
        ctx.getInput().setCursorPos((quiverAt[0] + 5) * scale, (quiverAt[1] + 4) * scale);
        ctx.waitTicks(2);
        ctx.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
        ctx.getInput().setCursorPos((quiverAt[0] - 40) * scale, (quiverAt[1] - 40) * scale);
        ctx.waitTicks(2);
        ctx.getInput().setCursorPos(15 * scale, 74 * scale);
        ctx.waitTicks(2);
        ctx.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
        int[] dragged = ctx.computeOnClient(mc -> new int[]{FlawzerConfig.INSTANCE.quiverX, FlawzerConfig.INSTANCE.quiverY});
        String click = ctx.computeOnClient(mc -> mc.gui.screen() instanceof dev.flawzer.addons.gui.HudEditor e
                ? e.lastClickForTest() : String.valueOf(mc.gui.screen()));
        log("/fs hud left-drag from " + java.util.Arrays.toString(quiverAt) + " -> " + java.util.Arrays.toString(dragged)
                + "; the press: " + click);
        check(dragged[0] == 10 && dragged[1] == 70, "holding left-click should drag the quiver display to 10, 70, got "
                + java.util.Arrays.toString(dragged));

        // Scroll up twice over it: 1.2 times as big. Scrolling over nothing changes nothing.
        String scrolled = ctx.computeOnClient(mc -> {
            var q = dev.flawzer.addons.feature.misc.HudElements.QUIVER;
            int w0 = q.size()[0];
            if (!(mc.gui.screen() instanceof dev.flawzer.addons.gui.HudEditor e)) {
                return "no editor";
            }
            boolean empty = e.mouseScrolled(300, 150, 0, 1);
            e.mouseScrolled(14, 74, 0, 1);
            e.mouseScrolled(14, 74, 0, 1);
            return w0 + " " + q.size()[0] + " " + FlawzerConfig.INSTANCE.quiverScale + " " + empty + " "
                    + dev.flawzer.addons.feature.misc.HudElements.ALL.stream().map(x -> x.name()).toList();
        });
        log("/fs hud scroll: width before, after, scale, scroll over nothing used, elements: " + scrolled);
        String[] sc = scrolled.split(" ", 5);
        check(sc.length == 5 && Float.parseFloat(sc[2]) == 1.2F && Integer.parseInt(sc[1]) >= Integer.parseInt(sc[0]) * 1.15
                && sc[3].equals("false") && !sc[4].contains("Packet"),
                "scrolling up twice over the quiver should make it 1.2x, and the editor has no Packet Safety HUD: " + scrolled);

        // The grid: on, moves snap to it; + makes it 15; close to the middle of the screen sticks to the middle.
        String grid = ctx.computeOnClient(mc -> {
            var e = (dev.flawzer.addons.gui.HudEditor) mc.gui.screen();
            var q = dev.flawzer.addons.feature.misc.HudElements.QUIVER;
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            StringBuilder out = new StringBuilder();
            e.clickButtonForTest("Grid");
            out.append("on ").append(c.hudGrid).append(" ").append(dev.flawzer.addons.gui.HudEditor.gridSize());
            e.moveForTest(q, 13, 72);
            out.append(" | 13,72 -> ").append(c.quiverX).append(",").append(c.quiverY);
            e.clickButtonForTest("+");
            out.append(" | + -> ").append(dev.flawzer.addons.gui.HudEditor.gridSize());
            e.moveForTest(q, 13, 72);
            out.append(" | 13,72 -> ").append(c.quiverX).append(",").append(c.quiverY);
            int w = q.size()[0];
            int middle = e.width / 2 - w / 2;
            e.moveForTest(q, middle + 3, 72);
            out.append(" | middle+3 -> ").append(c.quiverX == middle ? "middle" : String.valueOf(c.quiverX));
            e.clickButtonForTest("-");
            e.moveForTest(q, 10, 70);
            out.append(" | - -> ").append(dev.flawzer.addons.gui.HudEditor.gridSize()).append(", ").append(c.quiverX)
                    .append(",").append(c.quiverY);
            return out.toString();
        });
        ctx.getInput().setCursorPos(300 * scale, 150 * scale);
        ctx.waitTicks(3);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-48-hud-editor-grid"));
        log("/fs hud grid: " + grid);
        check(grid.equals("on true 10 | 13,72 -> 10,70 | + -> 15 | 13,72 -> 15,75 | middle+3 -> middle | - -> 10, 10,70"),
                "the grid should switch on, snap moves to it, grow with + and center things: " + grid);
        visualsOnly(ctx, "the /fs hud editor open, with the grid", 40);

        // Right-click on the quiver display: the menu opens on its card; Escape comes back to the editor.
        ctx.getInput().setCursorPos(14 * scale, 74 * scale);
        ctx.waitTicks(2);
        ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(5);
        String opened = ctx.computeOnClient(mc -> mc.gui.screen() instanceof FlawzerGui gui
                ? gui.categoryName() + ", Quiver Display at " + FlawzerGui.rowTop("Quiver Display") : String.valueOf(mc.gui.screen()));
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-19-opened-from-hud"));
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        String back = ctx.computeOnClient(mc -> mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName());
        int[] afterRight = ctx.computeOnClient(mc -> new int[]{FlawzerConfig.INSTANCE.quiverX, FlawzerConfig.INSTANCE.quiverY});
        log("/fs hud right-click: " + opened + "; Escape -> " + back + "; quiver still at " + java.util.Arrays.toString(afterRight));
        check(opened.startsWith("Misc, Quiver Display at ") && !opened.endsWith(" -1"),
                "right-click should open the menu on the Quiver Display card: " + opened);
        check(back.equals("HudEditor") && afterRight[0] == 10 && afterRight[1] == 70,
                "Escape should come back to /fs hud, the display where it was: " + back);

        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.hudGrid = false);
        ctx.setScreen(() -> null);
        ctx.waitTicks(5);
        int[] moved = ctx.computeOnClient(mc -> new int[]{FlawzerConfig.INSTANCE.quiverX, FlawzerConfig.INSTANCE.quiverY});
        Path movedShot = ctx.takeScreenshot("flawzer-world-49-quiver-moved");
        long movedAqua = pixelsNearIn(movedShot, 0x55FFFF, scale, 10, 70, 150, 90);
        long oldSpotAqua = pixelsNearIn(movedShot, 0x55FFFF, scale, qx, qy, qx + 130, qy + 16);
        log("/fs hud: screen " + editor + ", quiver moved to " + java.util.Arrays.toString(moved) + "; aqua pixels there "
                + movedAqua + ", at the old spot " + oldSpotAqua);
        check(editor.equals("HudEditor"), "/fs hud should open the HUD editor: " + editor);
        check(moved[0] == 10 && moved[1] == 70 && movedAqua >= 20 && oldSpotAqua < 5,
                "the quiver display should be drawn where it was moved to");

        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.quiverX = c.quiverY = Integer.MIN_VALUE;
            c.quiverScale = 1.0F;
            c.quiverAmounts.clear();
            c.quiverArrow = "";
            c.currentChat = "";
            FlawzerConfig.save();
        });
        s.runCommand("scoreboard objectives remove msb");
        s.runCommand("clear @p");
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
        world.getConnection().waitForChunksRender();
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
