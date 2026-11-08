package dev.flawzer.addons.config;

import dev.flawzer.addons.compat.Compat;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

public class FlawzerConfigScreen extends Screen {
    private final Screen parent;

    public FlawzerConfigScreen(Screen parent) {
        super(Component.literal("Flawzer Addons"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        int x = width / 2 - 100;
        int y = height / 4;

        int titleWidth = font.width(title);
        addRenderableWidget(new StringWidget(width / 2 - titleWidth / 2, 20, titleWidth, 9, title, font));

        toggle(x, y, "Info HUD", () -> c.infoHud, v -> c.infoHud = v);
        toggle(x, y + 24, "Only on SkyBlock", () -> c.onlyOnSkyblock, v -> c.onlyOnSkyblock = v);
        toggle(x, y + 48, "Jump Rings", () -> c.jumpRings, v -> c.jumpRings = v);
        toggle(x, y + 72, "Show Rings", () -> c.showRings, v -> c.showRings = v);
        toggle(x, y + 96, "Auto Bonzo (key B)", () -> c.autoBonzo, v -> c.autoBonzo = v);

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
            .bounds(x, height - 40, 200, 20).build());
    }

    private void toggle(int x, int y, String name, Supplier<Boolean> get, Consumer<Boolean> set) {
        addRenderableWidget(Button.builder(label(name, get.get()), b -> {
            set.accept(!get.get());
            b.setMessage(label(name, get.get()));
        }).bounds(x, y, 200, 20).build());
    }

    private static Component label(String name, boolean on) {
        return Component.literal(name + ": " + (on ? "§aON" : "§cOFF"));
    }

    @Override
    public void onClose() {
        FlawzerConfig.save();
        Compat.setScreen(minecraft, parent);
    }
}
