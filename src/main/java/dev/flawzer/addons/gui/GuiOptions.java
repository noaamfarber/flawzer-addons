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

    sealed interface Option permits Toggle, Slider, Range {
        String name();

        String description();
    }

    /** {@code auto}: the option clicks or turns for you, so it is tagged in the GUI. */
    record Toggle(String name, String description, boolean auto, BooleanSupplier get, Consumer<Boolean> set)
        implements Option {
    }

    record Slider(String name, String description, double min, double max, double step, String unit,
                  DoubleSupplier get, DoubleConsumer set) implements Option {
    }

    record Range(String name, String description, double min, double max, double step, String unit,
                 DoubleSupplier lower, DoubleSupplier upper, DoubleConsumer setLower, DoubleConsumer setUpper)
        implements Option {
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
                        new Toggle("For gate levers", "The eight gate levers in the F7 boss", true,
                            () -> c.leverForGate, v -> c.leverForGate = v),
                        new Toggle("For device levers", "The six levers of the lights device", true,
                            () -> c.leverForDevice, v -> c.leverForDevice = v))),
                new Feature("Relics", "Features for M7 relics",
                    () -> c.relics, v -> c.relics = v, List.of(
                        new Toggle("Relic aura", "Turns to a relic within 4.5 blocks and picks it up once in reach", true,
                            () -> c.relicAura, v -> c.relicAura = v),
                        new Toggle("Cauldron aura", "Turns to your cauldron within 6 blocks and places the relic. Turn off triggerbot for this", true,
                            () -> c.cauldronAura, v -> c.cauldronAura = v),
                        new Toggle("Cauldron triggerbot", "Places your relic when you look at its cauldron", true,
                            () -> c.cauldronTriggerbot, v -> c.cauldronTriggerbot = v),
                        new Toggle("Relic look", "On picking orange or red, turns to its cauldron and walks there", true,
                            () -> c.relicLook, v -> c.relicLook = v),
                        new Range("Yaw offset", "Random yaw added to Relic look's aim", -10, 10, 0.1, "°",
                            () -> c.relicYawOffsetMin, () -> c.relicYawOffsetMax,
                            v -> c.relicYawOffsetMin = v, v -> c.relicYawOffsetMax = v),
                        new Range("Pitch offset", "Random pitch added to Relic look's aim", -10, 10, 0.1, "°",
                            () -> c.relicPitchOffsetMin, () -> c.relicPitchOffsetMax,
                            v -> c.relicPitchOffsetMin = v, v -> c.relicPitchOffsetMax = v),
                        new Range("Rotation speed",
                            "Turn speed for Relic look and the auras, subject to the rotation duration limits",
                            30, 720, 1, "°/s",
                            () -> c.relicRotationSpeedMin, () -> c.relicRotationSpeedMax,
                            v -> c.relicRotationSpeedMin = v, v -> c.relicRotationSpeedMax = v),
                        new Toggle("Render spawn box", "Relic spawn spots; green when in reach", false,
                            () -> c.relicRenderSpawnBox, v -> c.relicRenderSpawnBox = v))),
                new Feature("Terminals", "Terminal triggerbot and hitboxes",
                    () -> c.terminals, v -> c.terminals = v, List.of(
                        new Toggle("Triggerbot", "Opens a terminal when your crosshair lands on it", true,
                            () -> c.terminalTriggerbot, v -> c.terminalTriggerbot = v),
                        new Toggle("Show Hitbox", "Terminal boxes through walls; green when in reach", false,
                            () -> c.terminalShowHitbox, v -> c.terminalShowHitbox = v))))),
            new Category("Movement", List.of(
                new Feature("Jump Rings", "Jumps at the edge of rings placed with /flawzer ring add",
                    () -> c.jumpRings, v -> c.jumpRings = v, List.of(
                        new Toggle("Show Rings", "Particles around every ring, jump and bonzo", false,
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
                            false, () -> c.bonzoJump, v -> c.bonzoJump = v))))),
            new Category("General", List.of(
                new Feature("Info HUD", "Shows the mod name and your dungeon floor",
                    () -> c.infoHud, v -> c.infoHud = v, List.of(
                        new Toggle("Only on SkyBlock", "Hide the HUD everywhere else", false,
                            () -> c.onlyOnSkyblock, v -> c.onlyOnSkyblock = v))))));
    }
}
