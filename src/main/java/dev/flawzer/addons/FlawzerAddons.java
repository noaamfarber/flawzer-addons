package dev.flawzer.addons;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.config.FlawzerConfigScreen;
import dev.flawzer.addons.feature.AutoBonzo;
import dev.flawzer.addons.feature.InfoHud;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.util.SkyblockState;
import net.fabricmc.api.ClientModInitializer;
import dev.flawzer.addons.compat.Compat;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

/** Client entrypoint: HUD, config screen, jump rings and auto Bonzo. */
public class FlawzerAddons implements ClientModInitializer {
    public static final String MOD_ID = FlawzerCommon.MOD_ID;
    public static final Logger LOGGER = FlawzerCommon.LOGGER;

    /** Screen to open on the next tick (opening directly from a command gets closed by the chat screen). */
    private static Screen pendingScreen;

    @Override
    public void onInitializeClient() {
        FlawzerConfig.load();
        AutoBonzo.register();
        InfoHud.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            SkyblockState.tick(client);
            JumpRings.tick(client);
            AutoBonzo.tick(client);
            if (pendingScreen != null) {
                Compat.setScreen(client, pendingScreen);
                pendingScreen = null;
            }
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(Compat.literal("flawzer")
                .executes(ctx -> {
                    pendingScreen = new FlawzerConfigScreen(null);
                    return 1;
                })
                .then(Compat.literal("ring")
                    .then(Compat.literal("add")
                        .executes(ctx -> addRing(ctx.getSource(), 3))
                        .then(Compat.argument("radius", DoubleArgumentType.doubleArg(0.5, 50))
                            .executes(ctx -> addRing(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "radius")))))
                    .then(Compat.literal("remove").executes(ctx -> removeRing(ctx.getSource())))
                    .then(Compat.literal("clear").executes(ctx -> {
                        int n = FlawzerConfig.INSTANCE.rings.size();
                        FlawzerConfig.INSTANCE.rings.clear();
                        FlawzerConfig.save();
                        msg(ctx.getSource(), "Removed " + n + " rings");
                        return 1;
                    }))
                    .then(Compat.literal("list").executes(ctx -> {
                        var rings = FlawzerConfig.INSTANCE.rings;
                        msg(ctx.getSource(), rings.size() + " rings:");
                        for (int i = 0; i < rings.size(); i++) {
                            JumpRings.Ring r = rings.get(i);
                            msg(ctx.getSource(), String.format(" #%d  %.1f %.1f %.1f  r=%.1f", i, r.x, r.y, r.z, r.radius));
                        }
                        return 1;
                    })))));

        LOGGER.info("Flawzer Addons client loaded");
    }

    private static int addRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(p.getX(), p.getY(), p.getZ(), radius));
        FlawzerConfig.save();
        msg(src, String.format("Added ring (radius %.1f) at your position", radius));
        return 1;
    }

    private static int removeRing(FabricClientCommandSource src) {
        int i = JumpRings.nearest(src.getPlayer());
        if (i < 0) {
            msg(src, "No rings to remove");
            return 0;
        }
        FlawzerConfig.INSTANCE.rings.remove(i);
        FlawzerConfig.save();
        msg(src, "Removed nearest ring");
        return 1;
    }

    private static void msg(FabricClientCommandSource src, String text) {
        src.sendFeedback(Component.literal("§b[Flawzer] §f" + text));
    }
}
