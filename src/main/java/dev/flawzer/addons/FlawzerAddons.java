package dev.flawzer.addons;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.AutoBonzo;
import dev.flawzer.addons.feature.InfoHud;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.feature.dungeons.LeverTriggerbot;
import dev.flawzer.addons.feature.dungeons.Relics;
import dev.flawzer.addons.feature.dungeons.Terminals;
import dev.flawzer.addons.feature.visuals.StarMobHighlighter;
import dev.flawzer.addons.gui.FlawzerGui;
import dev.flawzer.addons.util.DungeonRun;
import dev.flawzer.addons.util.SkyblockState;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.EndTick;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

public class FlawzerAddons implements ClientModInitializer {
    public static final String MOD_ID = "flawzer";
    public static final Logger LOGGER = FlawzerCommon.LOGGER;
    private static Screen pendingScreen;

    public void onInitializeClient() {
        FlawzerConfig.load();
        AutoBonzo.register();
        InfoHud.register();
        KeyMapping menuKey = Compat.registerKey(new KeyMapping("key.flawzer.open_menu", InputConstants.KEY_RSHIFT, AutoBonzo.CATEGORY));
        // Anything that moves, aims or uses an item runs at the START of the tick, before the player ticks and
        // sends this tick's movement packet. Doing it at the end puts the action after that packet, which the
        // server sees as out of order (GrimAC: Post) or as movement the inputs cannot explain (Simulation).
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            JumpRings.tick(client);
            AutoBonzo.tick(client);
            // Same order kittycat registers them in.
            Relics.tick(client);
            Terminals.tick(client);
            LeverTriggerbot.tick(client);
        });
        ClientTickEvents.END_CLIENT_TICK.register((EndTick)client -> {
            SkyblockState.tick(client);
            // Boxes are made during the tick so Minecraft draws them every frame until the next one.
            Terminals.renderTick(client);
            Relics.renderTick();
            DungeonRun.onClientTick(client);
            StarMobHighlighter.tick(client);
            while (menuKey.consumeClick()) {
                if (Compat.screen(client) == null) {
                    pendingScreen = new FlawzerGui(null);
                }
            }
            if (pendingScreen != null) {
                Compat.setScreen(client, pendingScreen);
                pendingScreen = null;
            }
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            // ZACA reads lines as they reach the chat window, so not the action bar.
            if (!overlay) {
                DungeonRun.onChatLine(message);
            }
            String unformatted = ChatFormatting.stripFormatting(message.getString());
            if (unformatted != null) {
                Relics.handleChat(unformatted);
            }
        });
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> Relics.onLevelChange());
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> StarMobHighlighter.onEntityLoad(entity));
        ClientCommandRegistrationCallback.EVENT
            .register(
                (ClientCommandRegistrationCallback)(dispatcher, registryAccess) -> dispatcher.register(
                    (LiteralArgumentBuilder)((LiteralArgumentBuilder)Compat.literal("flawzer").executes(ctx -> {
                            pendingScreen = new FlawzerGui(null);
                            return 1;
                        }))
                        .then(
                            ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Compat.literal("ring")
                                                .then(
                                                    ((LiteralArgumentBuilder)Compat.literal("add")
                                                            .executes(ctx -> addRing((FabricClientCommandSource)ctx.getSource(), 3.0)))
                                                        .then(
                                                            Compat.argument("radius", DoubleArgumentType.doubleArg(0.5, 50.0))
                                                                .executes(
                                                                    ctx -> addRing(
                                                                        (FabricClientCommandSource)ctx.getSource(), DoubleArgumentType.getDouble(ctx, "radius")
                                                                    )
                                                                )
                                                        )
                                                ))
                                            .then(
                                                ((LiteralArgumentBuilder)Compat.literal("bonzo")
                                                        .executes(ctx -> addBonzoRing((FabricClientCommandSource)ctx.getSource(), 1.0)))
                                                    .then(
                                                        Compat.argument("radius", DoubleArgumentType.doubleArg(0.5, 50.0))
                                                            .executes(
                                                                ctx -> addBonzoRing(
                                                                    (FabricClientCommandSource)ctx.getSource(), DoubleArgumentType.getDouble(ctx, "radius")
                                                                )
                                                            )
                                                    )
                                            ))
                                        .then(Compat.literal("remove").executes(ctx -> removeRing((FabricClientCommandSource)ctx.getSource()))))
                                    .then(Compat.literal("clear").executes(ctx -> {
                                        int n = FlawzerConfig.INSTANCE.rings.size();
                                        FlawzerConfig.INSTANCE.rings.clear();
                                        FlawzerConfig.save();
                                        msg((FabricClientCommandSource)ctx.getSource(), "Removed " + n + " rings");
                                        return 1;
                                    })))
                                .then(
                                    Compat.literal("list")
                                        .executes(
                                            ctx -> {
                                                List<JumpRings.Ring> rings = FlawzerConfig.INSTANCE.rings;
                                                msg((FabricClientCommandSource)ctx.getSource(), rings.size() + " rings:");

                                                for (int i = 0; i < rings.size(); i++) {
                                                    JumpRings.Ring r = rings.get(i);
                                                    String aim = r.isBonzo() ? String.format("  yaw=%.1f pitch=%.1f", r.yaw, r.pitch) : "";
                                                    msg(
                                                        (FabricClientCommandSource)ctx.getSource(),
                                                        String.format(
                                                            " #%d %s  %.1f %.1f %.1f  r=%.1f%s",
                                                            i,
                                                            r.isBonzo() ? "bonzo" : "jump",
                                                            r.x,
                                                            r.y,
                                                            r.z,
                                                            r.radius,
                                                            aim
                                                        )
                                                    );
                                                }

                                                return 1;
                                            }
                                        )
                                )
                        )
                )
            );
        // Short alias for the menu.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(Compat.literal("fa").executes(ctx -> {
                pendingScreen = new FlawzerGui(null);
                return 1;
            })));
        LOGGER.info("Flawzer Addons client loaded");
    }

    private static int addRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(p.getX(), p.getY(), p.getZ(), radius));
        FlawzerConfig.save();
        msg(src, String.format("Added ring (radius %.1f) at your position", radius));
        return 1;
    }

    private static int addBonzoRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        float yaw = p.getYRot();
        float pitch = p.getXRot();
        FlawzerConfig.INSTANCE.rings.add(JumpRings.Ring.bonzo(p.getX(), p.getY(), p.getZ(), radius, yaw, pitch));
        FlawzerConfig.save();
        msg(src, String.format("Added bonzo ring (radius %.1f, yaw %.1f, pitch %.1f)", radius, yaw, pitch));
        return 1;
    }

    private static int removeRing(FabricClientCommandSource src) {
        int i = JumpRings.nearest(src.getPlayer());
        if (i < 0) {
            msg(src, "No rings to remove");
            return 0;
        } else {
            FlawzerConfig.INSTANCE.rings.remove(i);
            FlawzerConfig.save();
            msg(src, "Removed nearest ring");
            return 1;
        }
    }

    private static void msg(FabricClientCommandSource src, String text) {
        src.sendFeedback(Component.literal("§b[Flawzer] §f" + text));
    }
}
