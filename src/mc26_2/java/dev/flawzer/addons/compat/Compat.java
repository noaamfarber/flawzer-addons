package dev.flawzer.addons.compat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** Minecraft 26.2+ implementation of the calls whose names change between versions. */
public final class Compat {
    private Compat() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        return ClientCommands.literal(name);
    }

    public static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name, ArgumentType<T> type) {
        return ClientCommands.argument(name, type);
    }

    public static KeyMapping registerKey(KeyMapping key) {
        return KeyMappingHelper.registerKeyMapping(key);
    }

    public static void actionBar(LocalPlayer player, Component message) {
        player.sendOverlayMessage(message);
    }

    public static void registerHud(Identifier id, HudText hud) {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, id, (g, tickCounter) ->
            hud.draw(sink(g)));
    }

    /** Text and item drawing on {@code g}, for HUD elements and the HUD editor. */
    public static HudText.Sink sink(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        return new HudText.Sink() {
            @Override
            public void text(String s, int x, int y, int color) {
                g.text(Minecraft.getInstance().font, s, x, y, color, true);
            }

            @Override
            public void item(net.minecraft.world.item.ItemStack stack, int x, int y) {
                g.item(stack, x, y);
            }

            @Override
            public void push(float x, float y, float scale) {
                g.pose().pushMatrix();
                g.pose().translate(x, y);
                g.pose().scale(scale, scale);
            }

            @Override
            public void pop() {
                g.pose().popMatrix();
            }
        };
    }

    public static Screen screen(Minecraft mc) {
        return mc.gui.screen();
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        mc.gui.setScreen(screen);
    }

    /** True when the player has hidden the HUD with F1 (26.2+ skips HUD rendering itself). */
    public static boolean hudHidden(Minecraft mc) {
        return false;
    }

    /** Where the camera is this frame (first person: the eyes). */
    public static Vec3 cameraPos(Minecraft mc) {
        return mc.gameRenderer.mainCamera().position();
    }

    /**
     * This frame's gizmo collection in the level renderer: gizmos made inside it (until it is closed) are drawn this
     * frame. Use it from LevelRenderEvents.BEFORE_GIZMOS, which runs just before the frame's gizmos are finalized.
     */
    public static net.minecraft.gizmos.Gizmos.TemporaryCollection frameGizmos(Minecraft mc) {
        return mc.levelRenderer.collectPerFrameRenderThreadGizmos();
    }

    /**
     * Asks Minecraft for typed text while {@code on} (26.2+ only deliver typed characters to a screen that asked, as
     * its own text boxes do); turns it off again with {@code on} false.
     */
    public static void textInput(Minecraft mc, net.minecraft.client.gui.components.events.GuiEventListener listener,
                                 boolean on) {
        mc.onTextInputFocusChange(listener, on);
    }
}
