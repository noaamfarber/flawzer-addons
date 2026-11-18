package dev.flawzer.addons;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.AutoBonzo;
import dev.flawzer.addons.feature.DungeonBreakerSwap;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.feature.P3Config;
import dev.flawzer.addons.feature.dungeons.DungeonBreaker;
import dev.flawzer.addons.feature.dungeons.LeverTriggerbot;
import dev.flawzer.addons.feature.dungeons.Relics;
import dev.flawzer.addons.feature.dungeons.Superboom;
import dev.flawzer.addons.feature.dungeons.Terminals;
import dev.flawzer.addons.feature.visuals.StarMobHighlighter;
import dev.flawzer.addons.gui.FlawzerGui;
import dev.flawzer.addons.util.DungeonRun;
import dev.flawzer.addons.util.Schedule;
import dev.flawzer.addons.util.SkyblockState;
import dev.flawzer.addons.util.Ticks;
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
import net.minecraft.client.Minecraft;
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
        // The Info HUD (the General category) is off for now: it is not registered.
        KeyMapping menuKey = Compat.registerKey(new KeyMapping("key.flawzer.open_menu", InputConstants.KEY_RSHIFT, AutoBonzo.CATEGORY));
        // Anything that moves, aims or uses an item runs at the START of the tick, before the player ticks and
        // sends this tick's movement packet. Doing it at the end puts the action after that packet, which the
        // server sees as out of order (GrimAC: Post) or as movement the inputs cannot explain (Simulation).
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            Ticks.advance();
            // kittycat registers its scheduler before its features.
            Schedule.tickClient(client);
            JumpRings.tick(client);
            AutoBonzo.tick(client);
            // Same order kittycat registers them in.
            Relics.tick(client);
            Terminals.tick(client);
            LeverTriggerbot.tick(client);
            DungeonBreaker.tick(client);
            Superboom.tick(client);
            // Last: after the Dungeon Breaker triggerbot, so its left click is never in the tick of this swap.
            DungeonBreakerSwap.tick(client);
        });
        ClientTickEvents.END_CLIENT_TICK.register((EndTick)client -> {
            SkyblockState.tick(client);
            // Boxes are made during the tick so Minecraft draws them every frame until the next one.
            JumpRings.renderTick(client);
            Terminals.renderTick(client);
            Relics.renderTick();
            DungeonRun.onClientTick(client);
            StarMobHighlighter.tick(client);
            DungeonBreaker.renderTick(client);
            Superboom.renderTick(client);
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
        // /fs opens the menu; /flawzer is the long name. Both carry every subcommand.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            for (String name : List.of("fs", "flawzer")) {
                dispatcher.register(Compat.literal(name)
                    .executes(ctx -> {
                        pendingScreen = new FlawzerGui(null);
                        return 1;
                    })
                    .then(DungeonBreaker.blocksCommand())
                    .then(Superboom.boomCommand())
                    .then(ringCommand())
                    .then(Compat.literal("p3")
                        .executes(ctx -> p3Help(ctx.getSource()))
                        .then(Compat.literal("clear").executes(ctx -> clearP3(ctx.getSource())))
                        .then(Compat.literal("export").executes(ctx -> exportP3(ctx.getSource())))
                        .then(Compat.literal("import")
                            .executes(ctx -> importP3(ctx.getSource(),
                                Minecraft.getInstance().keyboardHandler.getClipboard(), "clipboard"))
                            .then(Compat.argument("json", StringArgumentType.greedyString())
                                .executes(ctx -> importP3(ctx.getSource(),
                                    StringArgumentType.getString(ctx, "json"), "command"))))));
            }
        });
        LOGGER.info("FSM client loaded");
    }

    /** {@code ring add [radius] | bonzo [radius] | remove | clear | list}. */
    private static LiteralArgumentBuilder<FabricClientCommandSource> ringCommand() {
        return Compat.literal("ring")
            .then(Compat.literal("add")
                .executes(ctx -> addRing(ctx.getSource(), 3.0))
                .then(Compat.argument("radius", DoubleArgumentType.doubleArg(0.5, 50.0))
                    .executes(ctx -> addRing(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "radius")))))
            .then(Compat.literal("bonzo")
                .executes(ctx -> addBonzoRing(ctx.getSource(), 1.0))
                .then(Compat.argument("radius", DoubleArgumentType.doubleArg(0.5, 50.0))
                    .executes(ctx -> addBonzoRing(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "radius")))))
            .then(Compat.literal("edge")
                .executes(ctx -> addEdgeRing(ctx.getSource(), 3.0))
                .then(Compat.argument("radius", DoubleArgumentType.doubleArg(0.5, 50.0))
                    .executes(ctx -> addEdgeRing(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "radius")))))
            .then(Compat.literal("remove").executes(ctx -> removeRing(ctx.getSource())))
            .then(Compat.literal("clear").executes(ctx -> clearP3(ctx.getSource())))
            .then(Compat.literal("list").executes(ctx -> listRings(ctx.getSource())));
    }

    private static int p3Help(FabricClientCommandSource src) {
        msg(src, "P3 rings (" + FlawzerConfig.INSTANCE.rings.size() + "):");
        msg(src, " /fs ring add [radius] §7- jump ring where you stand: jumps when you step in");
        msg(src, " /fs ring edge [radius] §7- edge ring: jumps at block edges inside it");
        msg(src, " /fs ring bonzo [radius] §7- bonzo ring, aimed where you look");
        msg(src, " /fs ring remove | list");
        msg(src, " /fs p3 export §7- copy every ring and P3 setting to your clipboard");
        msg(src, " /fs p3 import [json] §7- replace them from your clipboard (or the json given)");
        msg(src, " /fs p3 clear §7- remove every jump, edge and bonzo ring");
        return 1;
    }

    /** The whole P3 config (rings and P3 settings) to the clipboard. */
    private static int exportP3(FabricClientCommandSource src) {
        Minecraft.getInstance().keyboardHandler.setClipboard(P3Config.export());
        msg(src, "Copied the P3 config (" + FlawzerConfig.INSTANCE.rings.size() + " ring(s) and the P3 settings) to your clipboard");
        return 1;
    }

    private static int importP3(FabricClientCommandSource src, String json, String from) {
        P3Config.Result r;
        try {
            r = P3Config.importFrom(json);
        } catch (IllegalArgumentException e) {
            msg(src, "§cCould not import the P3 config from the " + from + ": " + e.getMessage() + ". Nothing was changed");
            return 0;
        }
        msg(src, "Imported the P3 config from the " + from + ": " + r.jump() + " jump, " + r.edge() + " edge and "
            + r.bonzo() + " bonzo ring(s), " + r.settings() + " setting(s)");
        return 1;
    }

    /** The P3 config: every jump and bonzo ring. */
    private static int clearP3(FabricClientCommandSource src) {
        List<JumpRings.Ring> rings = FlawzerConfig.INSTANCE.rings;
        int bonzo = (int) rings.stream().filter(JumpRings.Ring::isBonzo).count();
        int edge = (int) rings.stream().filter(JumpRings.Ring::isEdge).count();
        int jump = rings.size() - bonzo - edge;
        rings.clear();
        FlawzerConfig.save();
        msg(src, "Cleared the P3 config: removed " + jump + " jump, " + edge + " edge and " + bonzo + " bonzo ring(s)");
        return 1;
    }

    private static int listRings(FabricClientCommandSource src) {
        List<JumpRings.Ring> rings = FlawzerConfig.INSTANCE.rings;
        msg(src, rings.size() + " rings:");
        for (int i = 0; i < rings.size(); i++) {
            JumpRings.Ring r = rings.get(i);
            String aim = r.isBonzo() ? String.format("  yaw=%.1f pitch=%.1f", r.yaw, r.pitch) : "";
            msg(src, String.format(" #%d %s  %.1f %.1f %.1f  r=%.1f%s", i, r.type,
                r.x, r.y, r.z, r.radius, aim));
        }
        return 1;
    }

    private static int addRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        // You are standing in it already: it jumps the next time you step in, not now.
        FlawzerConfig.INSTANCE.rings.add(new JumpRings.Ring(p.getX(), p.getY(), p.getZ(), radius).placedHere());
        FlawzerConfig.save();
        msg(src, String.format("Added ring (radius %.1f) at your position", radius));
        return 1;
    }

    private static int addEdgeRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        FlawzerConfig.INSTANCE.rings.add(JumpRings.Ring.edge(p.getX(), p.getY(), p.getZ(), radius));
        FlawzerConfig.save();
        msg(src, String.format("Added edge ring (radius %.1f) at your position", radius));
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
        src.sendFeedback(Component.literal("§b[FS] §f" + text));
    }
}
