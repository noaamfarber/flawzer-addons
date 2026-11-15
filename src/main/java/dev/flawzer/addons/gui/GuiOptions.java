package dev.flawzer.addons.gui;

import dev.flawzer.addons.config.FlawzerConfig;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/** What {@link FlawzerGui} shows: categories, their features, and each feature's options, bound to the config. */
final class GuiOptions {
    private GuiOptions() {
    }

    sealed interface Option permits Toggle, Slider {
        String name();

        String description();
    }

    record Toggle(String name, String description, BooleanSupplier get, Consumer<Boolean> set) implements Option {
    }

    record Slider(String name, String description, double min, double max, double step, String unit,
                  DoubleSupplier get, DoubleConsumer set) implements Option {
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
                        new Toggle("Triggerbot", "Opens a terminal when your crosshair lands on it",
                            () -> c.terminalTriggerbot, v -> c.terminalTriggerbot = v),
                        new Toggle("Show Hitbox", "Terminal boxes; green when in reach",
                            () -> c.terminalShowHitbox, v -> c.terminalShowHitbox = v))))),
            new Category("Movement", List.of(
                new Feature("Jump Rings", "Jumps at the edge of rings placed with /flawzer ring add",
                    () -> c.jumpRings, v -> c.jumpRings = v, List.of(
                        new Toggle("Show Rings", "Particles around every ring, jump and bonzo",
                            () -> c.showRings, v -> c.showRings = v))),
                new Feature("Bonzo Rings", "Shoots Bonzo's Staff at rings placed with /flawzer ring bonzo",
                    () -> c.bonzoRings, v -> c.bonzoRings = v, List.of(
                        new Slider("Ring early", "Extra ticks a bonzo ring fires early, on top of the turn time",
                            0, 6, 1, " ticks",
                            () -> c.bonzoEarlyTicks, v -> c.bonzoEarlyTicks = (int) Math.round(v)))),
                new Feature("Auto Bonzo", "Shoots Bonzo's Staff on its hotkey (Controls > Flawzer Addons)",
                    () -> c.autoBonzo, v -> c.autoBonzo = v, List.of(
                        new Slider("Key aim", "How far down the hotkey shot aims", 45, 90, 5, "°",
                            () -> c.bonzoPitch, v -> c.bonzoPitch = (float) v),
                        new Slider("Turn time", "Ticks to turn to the aim and back, hotkey and rings (0 = instant)",
                            0, 8, 1, " ticks",
                            () -> c.bonzoTurnTicks, v -> c.bonzoTurnTicks = (int) Math.round(v)),
                        new Toggle("Jump Before Bonzo", "Jump so the shot goes off on the way up, hotkey and rings",
                            () -> c.bonzoJump, v -> c.bonzoJump = v))))),
            new Category("Visuals", List.of(
                new Feature("Star Mob Highlighter", "Tracers to the last starred mobs left in your room",
                    () -> c.starMobHighlighter, v -> c.starMobHighlighter = v, List.of(
                        new Toggle("Tracer to last mobs",
                            "Draws a tracer to the remaining star mobs in your room once only a few are left alive",
                            () -> c.starTracer, v -> c.starTracer = v),
                        new Slider("Tracer when left",
                            "Tracers turn on when this many star mobs or fewer are left in your room",
                            1, 10, 1, "", () -> c.starTracerAt, v -> c.starTracerAt = (int) Math.round(v)),
                        new Toggle("Health colours", "Tracer starts green at full health and turns red as the mob loses health",
                            () -> c.starHealthColors, v -> c.starHealthColors = v),
                        new Toggle("Depth check", "Tracers only show where you can see the mob. Off: they show through walls",
                            () -> c.starDepthCheck, v -> c.starDepthCheck = v))))),
            new Category("General", List.of(
                new Feature("Info HUD", "Shows the mod name and your dungeon floor",
                    () -> c.infoHud, v -> c.infoHud = v, List.of(
                        new Toggle("Only on SkyBlock", "Hide the HUD everywhere else",
                            () -> c.onlyOnSkyblock, v -> c.onlyOnSkyblock = v))))));
    }
}
