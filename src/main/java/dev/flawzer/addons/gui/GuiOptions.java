package dev.flawzer.addons.gui;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.RingHistory;
import dev.flawzer.addons.feature.RingSets;
import java.util.AbstractList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** What {@link FlawzerGui} shows: categories, their features, and each feature's options, bound to the config. */
final class GuiOptions {
    private GuiOptions() {
    }

    sealed interface Option permits Toggle, Slider, ColorPicker, Buttons, RingSetRow, NewSetRow, SetManageRow {
        String name();

        String description();

        /** Whether the row shows right now (an option of a switch that is off stays hidden until it is turned on). */
        BooleanSupplier shown();
    }

    static final BooleanSupplier ALWAYS = () -> true;

    record Toggle(String name, String description, BooleanSupplier get, Consumer<Boolean> set, BooleanSupplier shown)
            implements Option {
        Toggle(String name, String description, BooleanSupplier get, Consumer<Boolean> set) {
            this(name, description, get, set, ALWAYS);
        }
    }

    record Slider(String name, String description, double min, double max, double step, String unit,
                  DoubleSupplier get, DoubleConsumer set, BooleanSupplier shown) implements Option {
        Slider(String name, String description, double min, double max, double step, String unit,
               DoubleSupplier get, DoubleConsumer set) {
            this(name, description, min, max, step, unit, get, set, ALWAYS);
        }
    }

    /** An RGB colour: a hue bar, a shade bar (white, the hue, black) and preset swatches. */
    record ColorPicker(String name, String description, IntSupplier get, IntConsumer set, BooleanSupplier shown)
            implements Option {
        ColorPicker(String name, String description, IntSupplier get, IntConsumer set) {
            this(name, description, get, set, ALWAYS);
        }
    }

    /** A small button on a row; its label can change (Start / Stop). */
    record Button(Supplier<String> label, Runnable action) {
        Button(String label, Runnable action) {
            this(() -> label, action);
        }
    }

    /** A row with a name, a line of text (it can change, e.g. to say what the last click did) and buttons. */
    record Buttons(String name, Supplier<String> text, List<Button> buttons) implements Option {
        @Override
        public String description() {
            return this.text.get();
        }

        @Override
        public BooleanSupplier shown() {
            return ALWAYS;
        }
    }

    /** One ring set: its name and rings, Add here / Export / Import buttons, and an on/off switch. */
    record RingSetRow(String set) implements Option {
        @Override
        public String name() {
            return "Ring set " + this.set;
        }

        @Override
        public String description() {
            return RingSets.describe(this.set);
        }

        @Override
        public BooleanSupplier shown() {
            return ALWAYS;
        }
    }

    /** The ring set manager's first row: type a name to make an empty set. */
    record NewSetRow() implements Option {
        @Override
        public String name() {
            return "New set";
        }

        @Override
        public String description() {
            String status = ringSetStatus();
            return status.isEmpty() ? "Make an empty ring set" : status;
        }

        @Override
        public BooleanSupplier shown() {
            return ALWAYS;
        }
    }

    /** One set in the ring set manager: Enable / Disable, Rename and Delete. */
    record SetManageRow(String set) implements Option {
        @Override
        public String name() {
            return "Manage " + this.set;
        }

        @Override
        public String description() {
            return RingSets.describe(this.set);
        }

        @Override
        public BooleanSupplier shown() {
            return ALWAYS;
        }
    }

    /** The ring set manager's rows: New set, then every set, as they are right now. */
    private static final List<Option> MANAGER_ROWS = new AbstractList<>() {
        private final NewSetRow newRow = new NewSetRow();

        @Override
        public Option get(int index) {
            return index == 0 ? this.newRow : new SetManageRow(RingSets.names().get(index - 1));
        }

        @Override
        public int size() {
            return 1 + RingSets.names().size();
        }
    };

    /** The ring set manager: one card, its switch Ring Sets itself. */
    static List<Category> ringSetManager() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        return List.of(new Category("Ring Sets", List.of(new Feature("Ring Sets",
            "Add, rename, delete, enable or disable sets. Off: every ring works, whatever its set",
            () -> c.ringSetsOn, v -> c.ringSetsOn = v, MANAGER_ROWS))));
    }

    /** What the last Ring Sets button did, and when (System.currentTimeMillis()), said on the Import row for a while. */
    private static String ringSetStatus = "";
    private static long ringSetStatusAt;
    private static final long STATUS_MS = 6000;

    static void ringSetStatus(String text) {
        ringSetStatus = text;
        ringSetStatusAt = System.currentTimeMillis();
    }

    /** The last Ring Sets message, or "" once it is old. For the playtest too. */
    static String ringSetStatus() {
        return System.currentTimeMillis() - ringSetStatusAt < STATUS_MS ? ringSetStatus : "";
    }

    static void exportSet(String set) {
        Minecraft.getInstance().keyboardHandler.setClipboard(RingSets.export(set));
        ringSetStatus("Copied " + set + " (" + RingSets.describe(set) + ") to your clipboard");
    }

    /** The clipboard into {@code into} (null: the set its export names). Only that set changes. */
    static void importSet(String into) {
        RingHistory.save("the set import");
        try {
            RingSets.Result r = RingSets.importSet(Minecraft.getInstance().keyboardHandler.getClipboard(), into);
            ringSetStatus("Imported " + r.total() + " ring(s) into " + r.name() + " (other sets unchanged)");
        } catch (IllegalArgumentException e) {
            RingHistory.discard();
            ringSetStatus("Could not import: " + e.getMessage());
        }
    }

    /** Start or stop the route recorder, into the set new rings go into. */
    static void toggleRecording() {
        if (dev.flawzer.addons.feature.RouteRecorder.recording()) {
            String set = dev.flawzer.addons.feature.RouteRecorder.set();
            int[] n = dev.flawzer.addons.feature.RouteRecorder.stop();
            ringSetStatus("Recorded " + n[0] + " jump, " + n[1] + " edge, " + n[2] + " bonzo into " + set);
        } else {
            String set = FlawzerConfig.INSTANCE.ringSet;
            dev.flawzer.addons.feature.RouteRecorder.start(set, Minecraft.getInstance().player);
            ringSetStatus("Recording into " + set + ": close the menu and run the route");
        }
    }

    private static String recordText() {
        if (dev.flawzer.addons.feature.RouteRecorder.recording()) {
            int[] n = dev.flawzer.addons.feature.RouteRecorder.counts();
            return "Recording into " + dev.flawzer.addons.feature.RouteRecorder.set() + ": " + n[0] + " jump, " + n[1]
                + " edge, " + n[2] + " bonzo so far";
        }
        return "Run the route: jumps, edge jumps and bonzo shots become rings in " + FlawzerConfig.INSTANCE.ringSet;
    }

    /** The rows of the Ring Sets card: import, record and ring size, then one row per set, as they are right now. */
    private static final List<Option> RING_SET_ROWS = new AbstractList<>() {
        private final Buttons importRow = new Buttons("Import a set",
            () -> ringSetStatus().isEmpty() ? "From your clipboard: replaces only the set it names" : ringSetStatus(),
            List.of(new Button("Import", () -> importSet(null))));
        private final Buttons recordRow = new Buttons("Record route", GuiOptions::recordText,
            List.of(new Button(() -> dev.flawzer.addons.feature.RouteRecorder.recording() ? "Stop" : "Start",
                GuiOptions::toggleRecording)));
        private final Slider sizeRow = new Slider("Recorded ring size", "The radius of the rings Record route places",
            0.5, 3, 0.25, " blocks", () -> FlawzerConfig.INSTANCE.recordRingSize,
            v -> FlawzerConfig.INSTANCE.recordRingSize = v);
        private final Buttons manageRow = new Buttons("Manage sets", () -> "Add, rename, delete, enable or disable sets",
            List.of(new Button("Open", () -> dev.flawzer.addons.FlawzerAddons.openScreen(
                FlawzerGui.ringSetManager(Minecraft.getInstance().gui.screen())))));

        @Override
        public Option get(int index) {
            return switch (index) {
                case 0 -> this.importRow;
                case 1 -> this.recordRow;
                case 2 -> this.sizeRow;
                case 3 -> this.manageRow;
                default -> new RingSetRow(RingSets.names().get(index - 4));
            };
        }

        @Override
        public int size() {
            return 4 + RingSets.names().size();
        }
    };

    /** "Position": opens /fs hud over the menu. */
    private static Buttons moveRow() {
        return new Buttons("Position", () -> "Left-click drag to move, scroll to resize (same as /fs hud)",
            List.of(new Button("Edit", () -> dev.flawzer.addons.FlawzerAddons.openScreen(
                new HudEditor(Minecraft.getInstance().gui.screen())))));
    }

    record Feature(String name, String description, BooleanSupplier enabled, Consumer<Boolean> setEnabled,
                   List<Option> options) {
    }

    record Category(String name, List<Feature> features) {
    }

    static List<Category> categories() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        return List.of(
            new Category("Dungeons", List.of(
                new Feature("Lever Triggerbot", "Right-clicks F7 levers the moment you look at them",
                    () -> c.leverTriggerbot, v -> c.leverTriggerbot = v, List.of(
                        new Toggle("For gate levers", "The eight gate levers in the F7 boss",
                            () -> c.leverForGate, v -> c.leverForGate = v),
                        new Toggle("For device levers", "The six levers of the lights device",
                            () -> c.leverForDevice, v -> c.leverForDevice = v))),
                new Feature("Relics", "Features for M7 relics",
                    () -> c.relics, v -> c.relics = v, List.of(
                        new Toggle("Cauldron triggerbot", "After you pick a relic, places it when you look at its cauldron",
                            () -> c.cauldronTriggerbot, v -> c.cauldronTriggerbot = v),
                        new Toggle("Render spawn box", "Relic spawn spots after Necron's last line; green when in reach",
                            () -> c.relicRenderSpawnBox, v -> c.relicRenderSpawnBox = v))),
                new Feature("Terminals", "Terminal triggerbot and hitboxes",
                    () -> c.terminals, v -> c.terminals = v, List.of(
                        new Toggle("Triggerbot", "Opens a terminal the moment you look at it, even past a teammate in front",
                            () -> c.terminalTriggerbot, v -> c.terminalTriggerbot = v),
                        new Toggle("Show Hitbox", "One box per terminal; green when in reach",
                            () -> c.terminalShowHitbox, v -> c.terminalShowHitbox = v))),
                new Feature("Dungeon Breaker",
                    "Holds left click on your highlighted blocks with the Dungeonbreaker. Edit them with /fs blocks",
                    () -> c.dungeonBreaker, v -> c.dungeonBreaker = v, List.of(
                        new Toggle("Triggerbot",
                            "Holds left click while the Dungeonbreaker is in hand and you look at a highlighted block",
                            () -> c.dungeonBreakerTriggerbot, v -> c.dungeonBreakerTriggerbot = v),
                        new Toggle("Show highlights", "Draws your highlighted blocks in their colours",
                            () -> c.dungeonBreakerHighlight, v -> c.dungeonBreakerHighlight = v),
                        new Toggle("Through walls", "Highlights show through blocks. Off: only where nothing is in the way",
                            () -> c.dungeonBreakerThroughWalls, v -> c.dungeonBreakerThroughWalls = v,
                            () -> c.dungeonBreakerHighlight),
                        new Toggle("Auto swap",
                            "Swaps to the Dungeonbreaker when you look at a block whose auto swap is on (/fs blocks add [color] on)",
                            () -> c.dungeonBreakerAutoSwap, v -> c.dungeonBreakerAutoSwap = v),
                        new Slider("Range", "How far away, looking at a block, it holds left click (and swaps, for swap blocks)",
                            1, 30, 0.5, " blocks", () -> c.dungeonBreakerSwapRange, v -> c.dungeonBreakerSwapRange = v,
                            () -> c.dungeonBreakerAutoSwap),
                        new Slider("Swap delay", "Ticks between the swap and the first left-click (at least 1)",
                            1, 10, 1, " ticks", () -> c.dungeonBreakerSwapDelay,
                            v -> c.dungeonBreakerSwapDelay = (int) Math.round(v), () -> c.dungeonBreakerAutoSwap),
                        new Toggle("Swap back",
                            "Back to your old slot once every highlighted block within 3 blocks of you is mined",
                            () -> c.dungeonBreakerSwapBack, v -> c.dungeonBreakerSwapBack = v, () -> c.dungeonBreakerAutoSwap),
                        new Slider("Swap back delay", "Ticks after the last block near you is mined before swapping back",
                            1, 20, 1, " ticks", () -> c.dungeonBreakerSwapBackDelay,
                            v -> c.dungeonBreakerSwapBackDelay = (int) Math.round(v),
                            () -> c.dungeonBreakerAutoSwap && c.dungeonBreakerSwapBack))),
                new Feature("Superboom",
                    "Left-clicks Superboom TNT on a gate, cracked wall or marked block you look at. Swaps never in one tick",
                    () -> c.superboom, v -> c.superboom = v, List.of(
                        new Toggle("Auto swap", "Swaps to the TNT for you. Off: only fires while you hold it",
                            () -> c.superboomAutoSwap, v -> c.superboomAutoSwap = v),
                        new Slider("Swap delay", "Ticks between swapping to the TNT and using it (at least 1)",
                            1, 10, 1, " ticks", () -> c.superboomSwapDelay, v -> c.superboomSwapDelay = (int) Math.round(v),
                            () -> c.superboomAutoSwap),
                        new Toggle("Swap back", "After an auto swap, back to your old slot. Off: stays on the TNT",
                            () -> c.superboomSwapBack, v -> c.superboomSwapBack = v, () -> c.superboomAutoSwap),
                        new Slider("Swap back delay", "Ticks after using the TNT before swapping back (at least 1)",
                            1, 20, 1, " ticks", () -> c.superboomSwapBackDelay,
                            v -> c.superboomSwapBackDelay = (int) Math.round(v),
                            () -> c.superboomAutoSwap && c.superboomSwapBack),
                        new Toggle("F7 gates", "The P3 gates, while they stand; 5 s before trying a gate again",
                            () -> c.superboomGates, v -> c.superboomGates = v),
                        new Toggle("Cracked walls", "Cracked walls 2x2 or bigger, only during the dungeon clear",
                            () -> c.superboomCrackedWalls, v -> c.superboomCrackedWalls = v),
                        new Toggle("Marked blocks",
                            "Blocks you mark with /fs boom add (only that block), drawn in red. /fs boom toggle: one on/off",
                            () -> c.superboomMarked, v -> c.superboomMarked = v),
                        new Slider("Range", "How close to a gate or cracked wall the block you look at may be (0 = on it)",
                            0, 3, 1, " blocks", () -> c.superboomRange, v -> c.superboomRange = (int) Math.round(v)))))),
            new Category("P3", List.of(
                new Feature("Jump Rings", "Jumps when you step into a ring placed with /fs ring add. /fs p3 export | import | clear",
                    () -> c.jumpRings, v -> c.jumpRings = v, List.of(
                        new Slider("Re-jump delay",
                            "Ticks after a jump ring jumped you before it jumps you again when you land back in it",
                            0, 20, 1, " ticks", () -> c.jumpRejumpDelay, v -> c.jumpRejumpDelay = (int) Math.round(v)),
                        new Toggle("Square rings",
                            "Jump rings are squares (radius = half the side), drawn and triggered as squares",
                            () -> c.squareJumpRings, v -> c.squareJumpRings = v))),
                new Feature("Edge Rings",
                    "After you walk into a ring from /fs ring edge, jumps at the edge of the block. Works with Jump Rings off",
                    () -> c.edgeRings, v -> c.edgeRings = v, List.of(
                        new Slider("Re-jump delay",
                            "Ticks after an edge ring jumped you before it jumps you again while you are still in it",
                            0, 20, 1, " ticks", () -> c.edgeRejumpDelay, v -> c.edgeRejumpDelay = (int) Math.round(v)),
                        new Toggle("Jump at the last tick",
                            "Jumps on the last tick you still have ground under you, for the longest jump at any speed",
                            () -> c.edgeLastTick, v -> c.edgeLastTick = v),
                        new Slider("Edge distance",
                            "With Jump at the last tick off: how far over the edge before it jumps (0 = at once)",
                            0, 0.25, 0.01, "", () -> c.edgeDistance, v -> c.edgeDistance = v),
                        new Toggle("Square edge rings",
                            "Edge rings are squares (radius = half the side), drawn and armed as squares",
                            () -> c.squareEdgeRings, v -> c.squareEdgeRings = v))),
                new Feature("Auto Bonzo",
                    "Shoots Bonzo's Staff on its hotkey (Controls > FSM) and at rings placed with /fs ring bonzo",
                    () -> c.autoBonzo, v -> c.autoBonzo = v, List.of(
                        new Toggle("Bonzo rings", "Shoots when you reach a bonzo ring",
                            () -> c.bonzoRings, v -> c.bonzoRings = v),
                        new Toggle("Auto swap", "Swaps to the staff for you. Off: only shoots while you hold it",
                            () -> c.bonzoAutoSwap, v -> c.bonzoAutoSwap = v),
                        new Toggle("Swap back", "After an auto swap, back to your old slot. Off: stays on the staff",
                            () -> c.bonzoSwapBack, v -> c.bonzoSwapBack = v),
                        new Slider("Swap back delay", "Ticks after the shot before swapping back from the staff",
                            1, 20, 1, " ticks", () -> c.bonzoSwapBackDelay,
                            v -> c.bonzoSwapBackDelay = (int) Math.round(v)),
                        new Slider("Ring early", "Extra ticks a bonzo ring fires early, on top of the turn time",
                            0, 6, 1, " ticks",
                            () -> c.bonzoEarlyTicks, v -> c.bonzoEarlyTicks = (int) Math.round(v)),
                        new Slider("Key aim", "How far down the hotkey shot aims", 45, 90, 5, "°",
                            () -> c.bonzoPitch, v -> c.bonzoPitch = (float) v),
                        new Slider("Turn time", "Ticks to turn to the aim and back, hotkey and rings (0 = instant)",
                            0, 8, 1, " ticks",
                            () -> c.bonzoTurnTicks, v -> c.bonzoTurnTicks = (int) Math.round(v)),
                        new Toggle("Jump Before Bonzo", "Jump so the shot goes off on the way up, hotkey and rings",
                            () -> c.bonzoJump, v -> c.bonzoJump = v))),
                new Feature("Show Rings", "Every ring as a line on the ground, through walls. Shows with particles off",
                    () -> c.showRings, v -> c.showRings = v, List.of(
                        new ColorPicker("Jump ring colour", "The colour of jump rings",
                            () -> c.jumpRingColor, v -> c.jumpRingColor = v & 0xFFFFFF),
                        new ColorPicker("Edge ring colour", "The colour of edge rings",
                            () -> c.edgeRingColor, v -> c.edgeRingColor = v & 0xFFFFFF),
                        new ColorPicker("Bonzo ring colour", "The colour of bonzo rings and their arrows",
                            () -> c.bonzoRingColor, v -> c.bonzoRingColor = v & 0xFFFFFF))),
                new Feature("Ring Sets",
                    "Only rings in sets switched on work and show. Off: every ring does. New set: /fs p3 set <name>",
                    () -> c.ringSetsOn, v -> c.ringSetsOn = v, RING_SET_ROWS))),
            new Category("Visuals", List.of(
                new Feature("Tracer to Last Mobs",
                    "Draws a tracer to the remaining star mobs in your room once only a few are left alive",
                    () -> c.starMobHighlighter, v -> c.starMobHighlighter = v, List.of(
                        new Slider("Tracer when left",
                            "Tracers turn on when this many star mobs or fewer are left in your room",
                            1, 10, 1, "", () -> c.starTracerAt, v -> c.starTracerAt = (int) Math.round(v)),
                        new Slider("Tracer width", "How thick the tracer lines are", 1, 10, 0.5, "",
                            () -> c.starTracerWidth, v -> c.starTracerWidth = (float) v),
                        new ColorPicker("Tracer colour", "The tracer colour while Health colours is off",
                            () -> c.starTracerColor, v -> c.starTracerColor = v & 0xFFFFFF),
                        new Toggle("Health colours", "Tracer starts green at full health and turns red as the mob loses health",
                            () -> c.starHealthColors, v -> c.starHealthColors = v),
                        new Toggle("Depth check", "Tracers only show where you can see the mob. Off: they show through walls",
                            () -> c.starDepthCheck, v -> c.starDepthCheck = v),
                        new Toggle("Mini boss alone",
                            "Tracer to a mini boss when it is the only starred mob left in the room. Off: none then",
                            () -> c.starMiniBossAlone, v -> c.starMiniBossAlone = v))))),
            new Category("Misc", List.of(
                new Feature("Current Chat Display",
                    "Displays a GUI element that indicates what chat you are in (e.g. Party, Guild, Coop, All).",
                    () -> c.currentChatDisplay, v -> c.currentChatDisplay = v, List.of(moveRow())),
                new Feature("Quiver Display", "Show the number of arrows you have.",
                    () -> c.quiverDisplay, v -> c.quiverDisplay = v, List.of(
                        new Buttons("When to show", () -> "Decide in what conditions to show the display.",
                            List.of(new Button(dev.flawzer.addons.feature.misc.Quiver::whenToShowLabel,
                                dev.flawzer.addons.feature.misc.Quiver::cycleWhenToShow))),
                        moveRow())),
                new Feature("Low Quiver Notification", "Notifies you when your quiver reaches a set amount of arrows.",
                    () -> c.lowQuiverNotification, v -> c.lowQuiverNotification = v, List.of(
                        new Toggle("Reminder After Run", "Reminds you to buy arrows after a Dungeons/Kuudra run if you're low.",
                            () -> c.reminderAfterRun, v -> c.reminderAfterRun = v),
                        new Slider("Low Quiver Amount", "Amount at which to notify you.", 50, 500, 50, "",
                            () -> c.lowQuiverAmount, v -> c.lowQuiverAmount = (int) Math.round(v)))))),
            new Category("Menu", List.of(
                new Feature("Menu size", "Makes this menu bigger or smaller, to any percent",
                    () -> c.menuSizeOn, v -> c.menuSizeOn = v, List.of(
                        new Slider("Size", "How big the menu is. Applied when you let go of the slider",
                            50, 200, 1, "%", () -> c.menuSize, v -> c.menuSize = v))))));
    }
}
