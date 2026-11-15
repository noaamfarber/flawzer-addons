package dev.flawzer.addons.config;

import dev.flawzer.addons.compat.Compat;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class FlawzerConfigScreen extends Screen {
    private final Screen parent;

    public FlawzerConfigScreen(Screen parent) {
        super(Component.literal("Flawzer Addons"));
        this.parent = parent;
    }

    protected void init() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        // Two columns so everything fits on a small window: general on the left, Bonzo on the right.
        int left = this.width / 2 - 205;
        int right = this.width / 2 + 5;
        int y = Math.max(40, this.height / 6);
        int titleWidth = this.font.width(this.title);
        this.addRenderableWidget(new StringWidget(this.width / 2 - titleWidth / 2, 20, titleWidth, 9, this.title, this.font));
        this.toggle(left, y, "Info HUD", () -> c.infoHud, v -> c.infoHud = v);
        this.toggle(left, y + 24, "Only on SkyBlock", () -> c.onlyOnSkyblock, v -> c.onlyOnSkyblock = v);
        this.toggle(left, y + 48, "Jump Rings", () -> c.jumpRings, v -> c.jumpRings = v);
        this.toggle(left, y + 72, "Show Rings", () -> c.showRings, v -> c.showRings = v);

        this.toggle(right, y, "Auto Bonzo (key B)", () -> c.autoBonzo, v -> c.autoBonzo = v);
        this.toggle(right, y + 24, "Bonzo Rings", () -> c.bonzoRings, v -> c.bonzoRings = v);
        this.toggle(right, y + 48, "Jump Before Bonzo", () -> c.bonzoJump, v -> c.bonzoJump = v);
        // Cycles 0 (instant) .. 8 ticks: how long AutoBonzo takes to turn to the aim and back.
        this.addRenderableWidget(Button.builder(turnLabel(c.bonzoTurnTicks), b -> {
            c.bonzoTurnTicks = (c.bonzoTurnTicks + 1) % 9;
            b.setMessage(turnLabel(c.bonzoTurnTicks));
        }).bounds(right, y + 72, 200, 20).build());
        // Cycles 0..6 ticks: how much earlier a bonzo ring fires, on top of the turn time.
        this.addRenderableWidget(Button.builder(earlyLabel(c.bonzoEarlyTicks), b -> {
            c.bonzoEarlyTicks = (c.bonzoEarlyTicks + 1) % 7;
            b.setMessage(earlyLabel(c.bonzoEarlyTicks));
        }).bounds(right, y + 96, 200, 20).build());
        // Cycles the hotkey aim 90 (straight down) .. 45 in 5-degree steps.
        this.addRenderableWidget(Button.builder(pitchLabel(c.bonzoPitch), b -> {
            c.bonzoPitch = c.bonzoPitch <= 45f ? 90f : c.bonzoPitch - 5f;
            b.setMessage(pitchLabel(c.bonzoPitch));
        }).bounds(right, y + 120, 200, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose())
            .bounds(this.width / 2 - 100, Math.max(y + 152, this.height - 28), 200, 20).build());
    }

    private void toggle(int x, int y, String name, Supplier<Boolean> get, Consumer<Boolean> set) {
        this.addRenderableWidget(Button.builder(label(name, get.get()), b -> {
            set.accept(!get.get());
            b.setMessage(label(name, get.get()));
        }).bounds(x, y, 200, 20).build());
    }

    private static Component label(String name, boolean on) {
        return Component.literal(name + ": " + (on ? "§aON" : "§cOFF"));
    }

    private static Component turnLabel(int ticks) {
        return Component.literal("Bonzo Turn: " + (ticks == 0 ? "§eInstant" : "§b" + ticks + " ticks"));
    }

    private static Component earlyLabel(int ticks) {
        return Component.literal("Bonzo Ring Early: §b" + ticks + " ticks");
    }

    private static Component pitchLabel(float pitch) {
        return Component.literal("Bonzo Key Aim: §b" + (int) pitch + "° down");
    }

    public void onClose() {
        FlawzerConfig.save();
        Compat.setScreen(this.minecraft, this.parent);
    }
}
