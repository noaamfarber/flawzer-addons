package dev.flawzer.addons;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.AutoBonzo;
import dev.flawzer.addons.feature.DungeonBreakerSwap;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.feature.RingHistory;
import dev.flawzer.addons.feature.RingSets;
import dev.flawzer.addons.feature.RouteRecorder;
import dev.flawzer.addons.feature.P3Config;
import dev.flawzer.addons.feature.dungeons.DungeonBreaker;
import dev.flawzer.addons.feature.dungeons.LeverTriggerbot;
import dev.flawzer.addons.feature.dungeons.Relics;
import dev.flawzer.addons.feature.dungeons.Superboom;
import dev.flawzer.addons.feature.dungeons.Terminals;
import dev.flawzer.addons.feature.visuals.StarMobHighlighter;
import dev.flawzer.addons.feature.misc.CurrentChatDisplay;
import dev.flawzer.addons.feature.misc.Quiver;
import dev.flawzer.addons.gui.FlawzerGui;
import dev.flawzer.addons.gui.HudEditor;
import dev.flawzer.addons.util.PartyTracker;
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
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

public class FlawzerAddons implements ClientModInitializer {
    public static final String MOD_ID = "flawzer";
    public static final Logger LOGGER = FlawzerCommon.LOGGER;
    private static Screen pendingScreen;

    /** Opens {@code screen} at the end of this tick (a command runs while the chat screen is still closing). */
    public static void openScreen(Screen screen) {
        pendingScreen = screen;
    }

    public void onInitializeClient() {
        FlawzerConfig.load();
        AutoBonzo.register();
        RouteRecorder.register();
        // The Packet Safety HUD is not in the menu any more: not drawn (its packet counting stays, for FsmActions).
        CurrentChatDisplay.register();
        Quiver.register();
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
            RouteRecorder.tick(client);
            // Boxes are made during the tick so Minecraft draws them every frame until the next one.
            JumpRings.renderTick(client);
            Terminals.renderTick(client);
            Relics.renderTick();
            DungeonRun.onClientTick(client);
            StarMobHighlighter.tick(client);
            DungeonBreaker.renderTick(client);
            Superboom.renderTick(client);
            CurrentChatDisplay.tick(client);
            Quiver.tick(client);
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
        // Star mob tracers: drawn every frame, just before the frame's gizmos are gathered.
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_GIZMOS.register(
            context -> StarMobHighlighter.onFrame(Minecraft.getInstance()));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            // ZACA reads lines as they reach the chat window, so not the action bar.
            if (!overlay) {
                DungeonRun.onChatLine(message);
            }
            String unformatted = ChatFormatting.stripFormatting(message.getString());
            if (unformatted != null) {
                Relics.handleChat(unformatted);
                if (!overlay) {
                    // Misc: read only, nothing is sent.
                    // Hypixel sends some blocks (the /p list, party joins) as one message of several lines.
                    for (String part : unformatted.split("\\R")) {
                        String line = part.trim();
                        PartyTracker.onChat(line);
                        CurrentChatDisplay.onChat(line);
                    }
                    Quiver.onChat(message);
                }
            }
        });
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> Relics.onLevelChange());
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> StarMobHighlighter.onEntityLoad(entity));
        // /fs opens the menu and carries every subcommand. There is no /flawzer, so /f does not complete to it.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            for (String name : List.of("fs")) {
                dispatcher.register(Compat.literal(name)
                    .executes(ctx -> {
                        pendingScreen = new FlawzerGui(null);
                        return 1;
                    })
                    .then(DungeonBreaker.blocksCommand())
                    .then(Superboom.boomCommand())
                    .then(ringCommand())
                    .then(Compat.literal("hud").executes(ctx -> {
                        pendingScreen = new HudEditor(null);
                        return 1;
                    }))
                    .then(Compat.literal("p3")
                        .executes(ctx -> p3Help(ctx.getSource()))
                        .then(Compat.literal("clear").executes(ctx -> clearP3(ctx.getSource())))
                        .then(Compat.literal("undo").executes(ctx -> undoRing(ctx.getSource())))
                        .then(Compat.literal("export").executes(ctx -> exportP3(ctx.getSource()))
                            .then(setArgument().executes(ctx -> exportSet(ctx.getSource(), setName(ctx)))))
                        .then(Compat.literal("sets").executes(ctx -> listSets(ctx.getSource())))
                        .then(Compat.literal("record")
                            .executes(ctx -> startRecording(ctx.getSource(), FlawzerConfig.INSTANCE.ringSet))
                            .then(newSetArgument().executes(ctx -> startRecording(ctx.getSource(), setName(ctx)))))
                        .then(Compat.literal("stop").executes(ctx -> stopRecording(ctx.getSource())))
                        .then(Compat.literal("set").then(newSetArgument()
                            .executes(ctx -> selectSet(ctx.getSource(), setName(ctx)))))
                        .then(Compat.literal("use").then(setArgument()
                            .executes(ctx -> useSet(ctx.getSource(), setName(ctx)))))
                        .then(Compat.literal("on").then(setArgument()
                            .executes(ctx -> switchSet(ctx.getSource(), setName(ctx), true))))
                        .then(Compat.literal("off").then(setArgument()
                            .executes(ctx -> switchSet(ctx.getSource(), setName(ctx), false))))
                        .then(Compat.literal("delete").then(setArgument()
                            .executes(ctx -> deleteSet(ctx.getSource(), setName(ctx)))))
                        .then(Compat.literal("importas").then(newSetArgument()
                            .executes(ctx -> importSet(ctx.getSource(),
                                Minecraft.getInstance().keyboardHandler.getClipboard(), setName(ctx)))))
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

    /** {@code ring add [radius] | bonzo [radius] | edge [radius] | remove | undo | clear | list}. */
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
            .then(Compat.literal("undo").executes(ctx -> undoRing(ctx.getSource())))
            .then(Compat.literal("clear").executes(ctx -> clearP3(ctx.getSource())))
            .then(Compat.literal("list").executes(ctx -> listRings(ctx.getSource())));
    }

    private static int p3Help(FabricClientCommandSource src) {
        msg(src, "P3 rings (" + FlawzerConfig.INSTANCE.rings.size() + "):");
        msg(src, " /fs ring add [radius] §7- jump ring where you stand: jumps when you step in");
        msg(src, " /fs ring edge [radius] §7- edge ring: jumps at block edges inside it");
        msg(src, " /fs ring bonzo [radius] §7- bonzo ring, aimed where you look");
        msg(src, " /fs ring remove | list");
        msg(src, " /fs ring undo §7- take back the last ring change (add, remove, clear or import)");
        msg(src, " /fs p3 export §7- copy every ring and P3 setting to your clipboard");
        msg(src, " /fs p3 import [json] §7- replace them from your clipboard (or the json given); a set's"
            + " export replaces only that set");
        msg(src, "Ring sets (now adding to §b" + FlawzerConfig.INSTANCE.ringSet + "§f):");
        msg(src, " /fs p3 set <name> §7- new rings go into this set (made if new)");
        msg(src, " /fs p3 use <name> §7- only this set on; /fs p3 on | off <name>");
        msg(src, " /fs p3 export <name> §7- copy just this set; /fs p3 importas <name> §7- clipboard into this set");
        msg(src, " /fs p3 sets §7- list them; /fs p3 delete <name>");
        msg(src, " /fs p3 record [name] §7- run the route: your jumps, edge jumps and bonzo shots become rings");
        msg(src, " /fs p3 stop §7- stop recording (/fs ring undo takes the whole recording back)");
        msg(src, " /fs p3 clear §7- remove every jump, edge and bonzo ring");
        return 1;
    }

    private static RequiredArgumentBuilder<FabricClientCommandSource, String> setArgument() {
        return Compat.argument("set", StringArgumentType.word())
            .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(RingSets.names(), builder));
    }

    /** A set name that may be new. */
    private static RequiredArgumentBuilder<FabricClientCommandSource, String> newSetArgument() {
        return setArgument();
    }

    private static String setName(CommandContext<FabricClientCommandSource> ctx) {
        return StringArgumentType.getString(ctx, "set");
    }

    /** A set the command names must exist; says so if it does not. */
    private static boolean known(FabricClientCommandSource src, String name) {
        if (RingSets.names().contains(name)) {
            return true;
        }
        msg(src, "§cNo ring set \"" + name + "\". /fs p3 sets lists them");
        return false;
    }

    private static int startRecording(FabricClientCommandSource src, String name) {
        if (!RingSets.validName(name)) {
            msg(src, "§cA set name is letters, digits, - and _ (up to 24)");
            return 0;
        }
        if (RouteRecorder.recording()) {
            msg(src, "§cAlready recording into " + RouteRecorder.set() + ". /fs p3 stop first");
            return 0;
        }
        RouteRecorder.start(name, src.getPlayer());
        msg(src, "Recording a route into §b" + name + "§f: run it, then /fs p3 stop. Your jumps, edge jumps and bonzo"
            + " shots become rings (" + RingSets.describe(name) + " in it now)");
        return 1;
    }

    private static int stopRecording(FabricClientCommandSource src) {
        String name = RouteRecorder.set();
        int[] n = RouteRecorder.stop();
        if (n == null) {
            msg(src, "Not recording. /fs p3 record [name] starts");
            return 0;
        }
        msg(src, "Recorded " + n[0] + " jump, " + n[1] + " edge and " + n[2] + " bonzo ring(s) into §b" + name
            + "§f. /fs ring undo takes the recording back");
        return 1;
    }

    private static int listSets(FabricClientCommandSource src) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        msg(src, "Ring sets" + (c.ringSetsOn ? "" : " §7(Ring Sets is off: every ring works)") + "§f:");
        for (String name : RingSets.names()) {
            msg(src, " " + (RingSets.isOn(name) ? "§aon " : "§7off ") + "§f" + name + " §7- " + RingSets.describe(name)
                + (name.equals(c.ringSet) ? " §b(adding here)" : ""));
        }
        return 1;
    }

    private static int selectSet(FabricClientCommandSource src, String name) {
        if (!RingSets.validName(name)) {
            msg(src, "§cA set name is letters, digits, - and _ (up to 24)");
            return 0;
        }
        RingSets.select(name);
        msg(src, "New rings now go into the set §b" + name + "§f (" + RingSets.describe(name) + ")");
        return 1;
    }

    private static int useSet(FabricClientCommandSource src, String name) {
        if (!known(src, name)) {
            return 0;
        }
        RingSets.useOnly(name);
        msg(src, "Using only the ring set §b" + name + "§f (" + RingSets.describe(name) + "); every other set is off");
        return 1;
    }

    private static int switchSet(FabricClientCommandSource src, String name, boolean on) {
        if (!known(src, name)) {
            return 0;
        }
        RingSets.setOn(name, on);
        msg(src, "Ring set §b" + name + "§f is " + (on ? "on" : "off"));
        return 1;
    }

    private static int deleteSet(FabricClientCommandSource src, String name) {
        if (!known(src, name)) {
            return 0;
        }
        RingHistory.save("deleting the ring set " + name);
        int gone = RingSets.delete(name);
        msg(src, (name.equals(RingSets.MAIN) ? "Emptied" : "Deleted") + " the ring set " + name + " (" + gone
            + " ring(s)). /fs ring undo brings them back");
        return 1;
    }

    private static int exportSet(FabricClientCommandSource src, String name) {
        if (!known(src, name)) {
            return 0;
        }
        Minecraft.getInstance().keyboardHandler.setClipboard(RingSets.export(name));
        msg(src, "Copied the ring set §b" + name + "§f (" + RingSets.describe(name) + ") to your clipboard");
        return 1;
    }

    private static int importSet(FabricClientCommandSource src, String json, String into) {
        RingHistory.save("the set import");
        RingSets.Result r;
        try {
            r = RingSets.importSet(json, into);
        } catch (IllegalArgumentException e) {
            RingHistory.discard();
            msg(src, "§cCould not import the ring set: " + e.getMessage() + ". Nothing was changed");
            return 0;
        }
        msg(src, "Imported the ring set §b" + r.name() + "§f: " + r.jump() + " jump, " + r.edge() + " edge and "
            + r.bonzo() + " bonzo ring(s)" + (r.replaced() > 0 ? ", replacing its " + r.replaced() + " old one(s)" : "")
            + ". Other sets are unchanged");
        return 1;
    }

    /** The whole P3 config (rings and P3 settings) to the clipboard. */
    private static int exportP3(FabricClientCommandSource src) {
        Minecraft.getInstance().keyboardHandler.setClipboard(P3Config.export());
        msg(src, "Copied the P3 config (" + FlawzerConfig.INSTANCE.rings.size() + " ring(s) and the P3 settings) to your clipboard");
        return 1;
    }

    private static int importP3(FabricClientCommandSource src, String json, String from) {
        if (json != null && RingSets.isSetExport(json)) {
            return importSet(src, json, null);
        }
        P3Config.Result r;
        RingHistory.save("the import (rings only; settings stay)");
        try {
            r = P3Config.importFrom(json);
        } catch (IllegalArgumentException e) {
            // Nothing changed, so nothing to undo.
            RingHistory.discard();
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
        RingHistory.save("the clear");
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
            msg(src, String.format(" #%d %s [%s%s]  %.1f %.1f %.1f  r=%.1f%s", i, r.type, r.set,
                RingSets.active(r) ? "" : ", off", r.x, r.y, r.z, r.radius, aim));
        }
        return 1;
    }

    private static int addRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        // You are standing in it already: it jumps the next time you step in, not now.
        RingHistory.save("the jump ring you added");
        FlawzerConfig.INSTANCE.rings.add(RingSets.place(new JumpRings.Ring(p.getX(), p.getY(), p.getZ(), radius).placedHere()));
        FlawzerConfig.save();
        msg(src, String.format("Added ring (radius %.1f) at your position, in the set %s", radius,
            FlawzerConfig.INSTANCE.ringSet));
        return 1;
    }

    private static int addEdgeRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        RingHistory.save("the edge ring you added");
        FlawzerConfig.INSTANCE.rings.add(RingSets.place(JumpRings.Ring.edge(p.getX(), p.getY(), p.getZ(), radius)));
        FlawzerConfig.save();
        msg(src, String.format("Added edge ring (radius %.1f) at your position, in the set %s", radius,
            FlawzerConfig.INSTANCE.ringSet));
        return 1;
    }

    private static int addBonzoRing(FabricClientCommandSource src, double radius) {
        LocalPlayer p = src.getPlayer();
        float yaw = p.getYRot();
        float pitch = p.getXRot();
        RingHistory.save("the bonzo ring you added");
        FlawzerConfig.INSTANCE.rings.add(RingSets.place(JumpRings.Ring.bonzo(p.getX(), p.getY(), p.getZ(), radius, yaw, pitch)));
        FlawzerConfig.save();
        msg(src, String.format("Added bonzo ring (radius %.1f, yaw %.1f, pitch %.1f), in the set %s", radius, yaw, pitch,
            FlawzerConfig.INSTANCE.ringSet));
        return 1;
    }

    private static int removeRing(FabricClientCommandSource src) {
        int i = JumpRings.nearest(src.getPlayer());
        if (i < 0) {
            msg(src, "No rings to remove");
            return 0;
        } else {
            RingHistory.save("removing the " + FlawzerConfig.INSTANCE.rings.get(i).type + " ring");
            FlawzerConfig.INSTANCE.rings.remove(i);
            FlawzerConfig.save();
            msg(src, "Removed nearest ring");
            return 1;
        }
    }

    private static int undoRing(FabricClientCommandSource src) {
        String what = RingHistory.undo();
        if (what == null) {
            msg(src, "Nothing to undo");
            return 0;
        }
        msg(src, "Undid " + what + " (" + FlawzerConfig.INSTANCE.rings.size() + " ring(s) now, " + RingHistory.size()
            + " more undo(s) left)");
        return 1;
    }

    private static void msg(FabricClientCommandSource src, String text) {
        src.sendFeedback(Component.literal("§b[FS] §f" + text));
    }
}
