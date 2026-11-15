package dev.flawzer.addons.gui;

import dev.flawzer.addons.config.FlawzerConfig;
import java.util.List;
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

    sealed interface Option permits Toggle, Slider, ColorPicker {
        String name();

        String description();
    }

    record Toggle(String name, String description, BooleanSupplier get, Consumer<Boolean> set) implements Option {
    }

    record Slider(String name, String description, double min, double max, double step, String unit,
                  DoubleSupplier get, DoubleConsumer set) implements Option {
    }

    /** An RGB colour: a hue bar, a shade bar (white, the hue, black) and preset swatches. */
    record ColorPicker(String name, String description, IntSupplier get, IntConsumer set) implements Option {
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
                    "Holds left click on your highlighted blocks with the Dungeonbreaker. Edit them with /fb blocks",
                    () -> c.dungeonBreaker, v -> c.dungeonBreaker = v, List.of(
                        new Toggle("Triggerbot",
                            "Holds left click while the Dungeonbreaker is in hand and you look at a highlighted block",
                            () -> c.dungeonBreakerTriggerbot, v -> c.dungeonBreakerTriggerbot = v),
                        new Toggle("Show highlights", "Draws your highlighted blocks in their colours",
                            () -> c.dungeonBreakerHighlight, v -> c.dungeonBreakerHighlight = v))))),
            new Category("P3", List.of(
                new Feature("Jump Rings", "Jumps at the edge of rings placed with /fb ring add. /fb p3 clear removes every ring",
                    () -> c.jumpRings, v -> c.jumpRings = v, List.of()),
                new Feature("Auto Bonzo",
                    "Shoots Bonzo's Staff on its hotkey (Controls > Flawzer Addons) and at rings placed with /fb ring bonzo",
                    () -> c.autoBonzo, v -> c.autoBonzo = v, List.of(
                        new Toggle("Bonzo rings", "Shoots when you reach a bonzo ring",
                            () -> c.bonzoRings, v -> c.bonzoRings = v),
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
                        new ColorPicker("Bonzo ring colour", "The colour of bonzo rings and their arrows",
                            () -> c.bonzoRingColor, v -> c.bonzoRingColor = v & 0xFFFFFF))))),
            new Category("Visuals", List.of(
                new Feature("Star Mob Highlighter", "Tracers to the last starred mobs left in your room",
                    () -> c.starMobHighlighter, v -> c.starMobHighlighter = v, List.of(
                        new Toggle("Tracer to last mobs",
                            "Draws a tracer to the remaining star mobs in your room once only a few are left alive",
                            () -> c.starTracer, v -> c.starTracer = v),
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
                            () -> c.starDepthCheck, v -> c.starDepthCheck = v))))));
    }
}
