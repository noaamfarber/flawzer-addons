package dev.flawzer.addons.compat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Minecraft 1.21.x implementation of the calls whose names change between versions. */
public final class Compat {
    private Compat() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        return ClientCommandManager.literal(name);
    }

    public static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name, ArgumentType<T> type) {
        return ClientCommandManager.argument(name, type);
    }

    public static KeyMapping registerKey(KeyMapping key) {
        return KeyBindingHelper.registerKeyBinding(key);
    }

    public static void actionBar(LocalPlayer player, Component message) {
        player.displayClientMessage(message, true);
    }

    public static void registerHud(Identifier id, HudText hud) {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, id, (g, tickCounter) ->
            hud.draw((s, x, y, color) -> g.drawString(Minecraft.getInstance().font, s, x, y, color, true)));
    }

    public static Screen screen(Minecraft mc) {
        return mc.screen;
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        mc.setScreen(screen);
    }

    /** True when the player has hidden the HUD with F1 (26.2+ skips HUD rendering itself). */
    public static boolean hudHidden(Minecraft mc) {
        return mc.options.hideGui;
    }
}
