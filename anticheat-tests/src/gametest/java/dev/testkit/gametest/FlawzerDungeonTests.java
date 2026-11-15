package dev.testkit.gametest;

import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.FlawzerGui;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;

import net.minecraft.client.CameraType;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The dungeon features ported from kittycat, and the new Flawzer menu, in a plain singleplayer world.
 *
 * <p>This is a <b>functional and visual</b> check, not an anticheat one: the integrated server has no anticheat, so
 * nothing here says whether Grim or Hypixel would flag these features. It proves each feature actually sends its
 * click (counted on the server as it arrives), that it leaves alone what it should, and it screenshots the menu.
 *
 * <p>Run:  {@code ./gradlew runClientGameTest -Pscenario=flawzer-dungeon}
 */
public class FlawzerDungeonTests implements FabricClientGameTest {
    private static final String NAME = "90-flawzer-dungeon";

    private static final BlockPos GATE_LEVER = new BlockPos(106, 124, 113);
    /** Same kind of lever, not in kittycat's list: the triggerbot must leave it alone. */
    private static final BlockPos OTHER_LEVER = new BlockPos(104, 124, 113);
    private static final BlockPos RED_CAULDRON = new BlockPos(51, 7, 42);

    /** Interactions the server received, keyed by what was clicked. */
    private static final Map<String, AtomicInteger> serverClicks = new ConcurrentHashMap<>();
    private static boolean hooked;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        SuiteVerdict.expect(NAME);
        hookServer();
        int[] oldSize = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        ctx.getInput().resizeWindow(1600, 900);
        ctx.runOnClient(mc -> {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.bobView().set(false);
            allOff();
        });

        try (TestSingleplayerContext world = ctx.worldBuilder().setUseConsistentSettings(true).create()) {
            world.getServer().runCommand("time set noon");
            // Creative: the first teleport lands in mid-air before the platform exists, and survival dies of the fall
            // (a death screen is open, so every feature rightly does nothing).
            world.getServer().runCommand("gamemode creative @a");
            // Arrive first: /fill and /setblock skip chunks that are not loaded.
            world.getServer().runCommand("tp @p 106.5 124 111.5 0 0");
            ctx.waitTicks(5);
            world.getClientLevel().waitForChunksRender();
            buildLeverRoom(world);
            world.getServer().runCommand("tp @p 106.5 124 111.5 0 0");
            ctx.waitTicks(5);
            boolean levers = world.getServer().computeOnServer(server ->
                server.overworld().getBlockState(GATE_LEVER).is(net.minecraft.world.level.block.Blocks.LEVER)
                    && server.overworld().getBlockState(OTHER_LEVER).is(net.minecraft.world.level.block.Blocks.LEVER));
            check(levers, "premise: the two levers were not placed");
            String where = ctx.computeOnClient(mc -> mc.player.isAlive() + " " + mc.screen + " "
                + mc.player.blockPosition().toShortString());
            check(where.equals("true null 106, 124, 111"), "premise: player alive, no screen, on the platform; got " + where);

            menuScreenshots(ctx);
            leverTriggerbot(ctx, world);
            terminals(ctx, world);
            relicAura(ctx, world);
            cauldron(ctx, world);
            SuiteVerdict.finished(NAME);
        } finally {
            ctx.runOnClient(mc -> {
                allOff();
                mc.options.keyUp.setDown(false);
            });
            ctx.getInput().resizeWindow(oldSize[0], oldSize[1]);
        }
    }

    // ------------------------------------------------------------------------------------------------ menu

    private void menuScreenshots(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            c.leverTriggerbot = true;
            c.leverForGate = true;
            c.relics = true;
            c.relicAura = true;
            c.cauldronTriggerbot = true;
            c.relicYawOffsetMin = -2.0;
            c.relicYawOffsetMax = 2.5;
            c.relicPitchOffsetMin = -1.0;
            c.relicPitchOffsetMax = 1.0;
            c.terminals = true;
            c.terminalShowHitbox = true;
        });
        ctx.setScreen(() -> new FlawzerGui(null));
        ctx.waitTicks(10);
        int scale = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        int guiW = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int guiH = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        // FlawzerGui's layout: window w x h centred, 118 sidebar, cards from y + 44, 34 high, 6 apart.
        int w = Math.min(guiW - 20, 460);
        int h = Math.min(guiH - 20, 280);
        int x = (guiW - w) / 2;
        int y = (guiH - h) / 2;
        int cardX = x + 118 + 14 + 40;
        log("gui scale " + scale + ", gui " + guiW + "x" + guiH + ", window at " + x + "," + y + " size " + w + "x" + h);

        // 1. Dungeons: Lever Triggerbot and Terminals open, hovering an AUTO option.
        click(ctx, scale, cardX, y + 44 + 17);                 // Lever Triggerbot (opens: 34 + 4 + 2*22 + 4 = 86)
        click(ctx, scale, cardX, y + 44 + 86 + 6 + 40 + 17);   // Terminals, below Relics
        ctx.getInput().setCursorPos((cardX + 20) * scale, (y + 44 + 34 + 4 + 11) * scale);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-1-dungeons"));

        // 2. Relics open, then scrolled down to its ranges.
        click(ctx, scale, cardX, y + 44 + 17);                 // close Lever Triggerbot
        click(ctx, scale, cardX, y + 44 + 40 + 40 + 17);       // close Terminals
        click(ctx, scale, cardX, y + 44 + 40 + 17);            // open Relics
        ctx.getInput().setCursorPos((cardX + 20) * scale, (y + 44 + 40 + 34 + 4 + 22 + 11) * scale);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-2-relics"));
        ctx.getInput().scroll(-6);
        ctx.waitTicks(15);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-3-relics-ranges"));

        // 3. Movement, with Auto Bonzo's sliders open.
        click(ctx, scale, x + 50, y + 44 + 23 + 10);
        ctx.waitTicks(3);
        click(ctx, scale, cardX, y + 44 + 40 + 40 + 17);
        ctx.getInput().setCursorPos(10, 10);
        ctx.waitTicks(10);
        log("screenshot " + ctx.takeScreenshot("flawzer-gui-4-movement"));

        ctx.setScreen(() -> null);
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> allOff());
    }

    private static void click(ClientGameTestContext ctx, int scale, double guiX, double guiY) {
        ctx.getInput().setCursorPos(guiX * scale, guiY * scale);
        ctx.waitTick();
        ctx.getInput().pressMouse(0);
        ctx.waitTicks(2);
    }

    // ------------------------------------------------------------------------------------- lever triggerbot

    private static void buildLeverRoom(TestSingleplayerContext world) {
        var s = world.getServer();
        s.runCommand("fill 100 123 105 112 123 117 minecraft:stone");
        s.runCommand("fill 100 124 105 112 128 117 minecraft:air");
        s.runCommand("setblock 106 124 114 minecraft:stone");
        s.runCommand("setblock 104 124 114 minecraft:stone");
        s.runCommand("setblock 106 124 113 minecraft:lever[face=wall,facing=north,powered=false]");
        s.runCommand("setblock 104 124 113 minecraft:lever[face=wall,facing=north,powered=false]");
    }

    private void leverTriggerbot(ClientGameTestContext ctx, TestSingleplayerContext world) {
        // Control 1: feature off, looking at the gate lever: nothing happens.
        look(ctx, Vec3.atCenterOf(GATE_LEVER).add(0, 0, 0.3));
        ctx.waitTicks(10);
        check(!powered(world, GATE_LEVER), "gate lever flipped with the triggerbot off");
        boolean onLever = ctx.computeOnClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
            && b.getBlockPos().equals(GATE_LEVER));
        check(onLever, "premise: crosshair is not on the gate lever");

        // Control 2: feature on, looking at a lever that is not an F7 lever: nothing happens.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.leverTriggerbot = true;
            FlawzerConfig.INSTANCE.leverForGate = true;
        });
        look(ctx, Vec3.atCenterOf(OTHER_LEVER).add(0, 0, 0.3));
        ctx.waitTicks(10);
        check(!powered(world, OTHER_LEVER), "a lever outside kittycat's list was flipped");

        // The real thing: looking at the F7 gate lever flips it within a few ticks.
        look(ctx, Vec3.atCenterOf(GATE_LEVER).add(0, 0, 0.3));
        int waited = 0;
        while (!powered(world, GATE_LEVER) && waited < 20) {
            ctx.waitTick();
            waited++;
            String state = ctx.computeOnClient(mc -> String.format(java.util.Locale.ROOT,
                "hit=%s mode=%s screen=%s overlay=%s clientPowered=%s yaw=%.1f pitch=%.1f",
                mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b ? b.getType() + "@" + b.getBlockPos().toShortString()
                    : String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType()),
                mc.gameMode.getPlayerMode(), mc.screen, mc.getOverlay(),
                mc.level.getBlockState(GATE_LEVER).getValue(BlockStateProperties.POWERED),
                mc.player.getYRot(), mc.player.getXRot()));
            log("lever tick " + waited + ": " + state + " clientUse=" + clicks("lever-client")
                + " serverUse=" + clicks("lever-server") + " serverPowered=" + powered(world, GATE_LEVER));
        }
        check(powered(world, GATE_LEVER), "gate lever not flipped within 20 ticks with the triggerbot on");
        log("lever triggerbot: gate lever flipped after " + waited + " ticks; other lever powered="
            + powered(world, OTHER_LEVER));
        // And only once inside the 21-tick cooldown.
        ctx.waitTicks(10);
        check(powered(world, GATE_LEVER), "gate lever was flipped back inside the cooldown");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.leverTriggerbot = false);
    }

    private static boolean powered(TestSingleplayerContext world, BlockPos pos) {
        return world.getServer().computeOnServer(server ->
            server.overworld().getBlockState(pos).getValue(BlockStateProperties.POWERED));
    }

    // ------------------------------------------------------------------------------------------- terminals

    private void terminals(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        s.runCommand("summon minecraft:armor_stand 108.5 124 111.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        // Two more ahead of the player but out of the 3-block crosshair ray: these draw red.
        s.runCommand("summon minecraft:armor_stand 111.5 124 108.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        s.runCommand("summon minecraft:armor_stand 111.5 124 114.5 {CustomName:\"Inactive Terminal\",CustomNameVisible:1b,NoGravity:1b}");
        ctx.waitTicks(5);
        int stands = ctx.computeOnClient(mc -> {
            int n = 0;
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof ArmorStand && "Inactive Terminal".equals(e.getName().getString())) {
                    n++;
                }
            }
            return n;
        });
        check(stands == 3, "premise: expected 3 terminal stands on the client, saw " + stands);

        // Triggerbot off: looking at a terminal sends nothing.
        look(ctx, new Vec3(108.5, 125.0, 111.5));
        ctx.waitTicks(10);
        check(clicks("terminal") == 0, "terminal clicked with the triggerbot off");

        // Triggerbot on: one click, and no more while the crosshair stays on the same terminal.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = true;
            FlawzerConfig.INSTANCE.terminalTriggerbot = true;
            FlawzerConfig.INSTANCE.terminalShowHitbox = true;
        });
        ctx.waitTicks(20);
        int count = clicks("terminal");
        log("terminal triggerbot: server received " + count + " interaction(s) in 20 ticks on one terminal");
        check(count == 1, "expected exactly 1 terminal click, got " + count);

        // Show Hitbox: the near terminal is in reach (green), the far ones are not (red).
        ctx.waitTicks(5);
        log("screenshot " + ctx.takeScreenshot("flawzer-world-5-terminal-hitboxes"));
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.terminals = false;
            FlawzerConfig.INSTANCE.terminalTriggerbot = false;
            FlawzerConfig.INSTANCE.terminalShowHitbox = false;
        });
        s.runCommand("kill @e[type=minecraft:armor_stand]");
    }

    // --------------------------------------------------------------------------------------------- relics

    private void relicAura(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        s.runCommand("summon minecraft:armor_stand 106.5 124 109.5 {NoGravity:1b,equipment:{head:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:custom_name\":\"Corrupted Red Relic\"}}}}");
        ctx.waitTicks(5);
        boolean hasRelic = ctx.computeOnClient(mc -> {
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof ArmorStand a && a.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                    .getDisplayName().getString().contains("Relic")) {
                    return true;
                }
            }
            return false;
        });
        check(hasRelic, "premise: relic armor stand with a named head is not on the client");

        // Aura on but not in the F7 boss yet: nothing.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.relics = true;
            FlawzerConfig.INSTANCE.relicAura = true;
        });
        ctx.waitTicks(10);
        check(clicks("relic") == 0, "relic aura clicked outside the F7 boss");

        // Maxor's line puts us "in the boss"; the aura then turns to the relic and right-clicks it.
        s.runCommand("tellraw @a \"[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!\"");
        ctx.waitTicks(40);
        int count = clicks("relic");
        log("relic aura: server received " + count + " interaction(s) with the relic in 40 ticks (it turns first)");
        check(count > 0, "relic aura sent nothing after Maxor's line");
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.relicAura = false);
        s.runCommand("kill @e[type=minecraft:armor_stand]");
    }

    private void cauldron(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var s = world.getServer();
        s.runCommand("tp @p 51.5 30 45.5 180 30");
        ctx.waitTicks(5);
        world.getClientLevel().waitForChunksRender();
        s.runCommand("fill 47 6 38 55 6 47 minecraft:stone");
        s.runCommand("fill 47 7 38 55 11 47 minecraft:air");
        s.runCommand("setblock 51 7 42 minecraft:cauldron");
        s.runCommand("tp @p 51.5 7 45.5 180 30");
        s.runCommand("item replace entity @p weapon.mainhand with minecraft:player_head[custom_name=\"Corrupted Red Relic\"]");
        ctx.waitTicks(5);
        boolean ready = world.getServer().computeOnServer(server ->
            server.overworld().getBlockState(RED_CAULDRON).is(net.minecraft.world.level.block.Blocks.CAULDRON));
        String held = ctx.computeOnClient(mc -> mc.player.getMainHandItem().getHoverName().getString());
        check(ready && held.equals("Corrupted Red Relic"),
            "premise: cauldron placed=" + ready + ", holding '" + held + "'");

        // Cauldron aura: holding the red relic within 6 blocks of its cauldron clicks it.
        ctx.runOnClient(mc -> {
            FlawzerConfig.INSTANCE.relics = true;
            FlawzerConfig.INSTANCE.cauldronAura = true;
        });
        ctx.waitTicks(30);
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.cauldronAura = false);
        int aura = clicks("cauldron");
        // Let the aura's last packets land before anything is counted again.
        ctx.waitTicks(10);
        log("cauldron aura: server received " + aura + " use(s) on the red cauldron in 30 ticks (it turns first), "
            + clicks("cauldron") + " once settled");
        check(aura > 0, "cauldron aura sent nothing");
        // The head the aura placed may sit in front of the cauldron; rebuild the spot.
        s.runCommand("fill 47 7 38 55 11 47 minecraft:air");
        s.runCommand("setblock 51 7 42 minecraft:cauldron");
        s.runCommand("item replace entity @p weapon.mainhand with minecraft:player_head[custom_name=\"Corrupted Red Relic\"]");

        // Control: everything off, crosshair on the cauldron: nothing clicks it.
        serverClicks.remove("cauldron");
        look(ctx, Vec3.atCenterOf(RED_CAULDRON));
        ctx.waitTicks(10);
        String onCauldron = ctx.computeOnClient(mc -> String.valueOf(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
            ? b.getBlockPos().toShortString() : mc.hitResult == null ? null : mc.hitResult.getType()));
        check(clicks("cauldron") == 0, "cauldron clicked with every feature off: " + clicks("cauldron"));
        check(onCauldron.equals("51, 7, 42"), "premise: crosshair is not on the red cauldron but on " + onCauldron);

        // Cauldron triggerbot: armed by the pick-up message, fires once when the crosshair is on the cauldron.
        ctx.runOnClient(mc -> FlawzerConfig.INSTANCE.cauldronTriggerbot = true);
        ctx.waitTicks(10);
        check(clicks("cauldron") == 0, "cauldron triggerbot fired before the relic was picked: " + clicks("cauldron"));
        String name = ctx.computeOnClient(mc -> mc.player.getName().getString());
        s.runCommand("tellraw @a \"" + name + " picked the Corrupted Red Relic!\"");
        ctx.waitTicks(15);
        int trigger = clicks("cauldron");
        log("cauldron triggerbot: server received " + trigger + " use(s) on the red cauldron in 15 ticks");
        check(trigger == 1, "expected exactly 1 cauldron triggerbot click, got " + trigger);
    }

    // -------------------------------------------------------------------------------------------- helpers

    private static void hookServer() {
        if (hooked) {
            return;
        }
        hooked = true;
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer && entity instanceof ArmorStand stand) {
                String key = stand.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getDisplayName()
                    .getString().contains("Relic") ? "relic" : "terminal";
                serverClicks.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (hit.getBlockPos().equals(GATE_LEVER)) {
                serverClicks.computeIfAbsent(player instanceof ServerPlayer ? "lever-server" : "lever-client",
                    k -> new AtomicInteger()).incrementAndGet();
            }
            if (player instanceof ServerPlayer && hit.getBlockPos().equals(RED_CAULDRON)) {
                serverClicks.computeIfAbsent("cauldron", k -> new AtomicInteger()).incrementAndGet();
            }
            return InteractionResult.PASS;
        });
    }

    private static int clicks(String key) {
        AtomicInteger n = serverClicks.get(key);
        return n == null ? 0 : n.get();
    }

    private static void look(ClientGameTestContext ctx, Vec3 target) {
        ctx.runOnClient(mc -> mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, target));
        ctx.waitTicks(2);
    }

    private static void allOff() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.leverTriggerbot = c.leverForGate = c.leverForDevice = false;
        c.relics = c.relicAura = c.cauldronAura = c.cauldronTriggerbot = c.relicLook = c.relicRenderSpawnBox = false;
        c.terminals = c.terminalTriggerbot = c.terminalShowHitbox = false;
        FlawzerConfig.save();
    }

    private static void check(boolean ok, String failure) {
        if (!ok) {
            throw new AssertionError("[" + NAME + "] " + failure);
        }
    }

    private static void log(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
