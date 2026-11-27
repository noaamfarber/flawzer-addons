package dev.flawzer.addons.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.flawzer.addons.FlawzerAddons;
import dev.flawzer.addons.feature.JumpRings;
import dev.flawzer.addons.feature.dungeons.DungeonBreaker;
import dev.flawzer.addons.feature.dungeons.Superboom;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

public class FlawzerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("flawzer.json");
    public static FlawzerConfig INSTANCE = new FlawzerConfig();
    public boolean infoHud = true;
    public boolean onlyOnSkyblock = true;
    public int hudX = 4;
    public int hudY = 4;
    public boolean jumpRings = true;
    /** Ticks after a jump ring jumped you before it can jump you again (landing back inside it re-arms it). */
    public int jumpRejumpDelay = 5;
    /** Jump rings are squares (the radius is half the side), drawn and checked as such. */
    public boolean squareJumpRings = false;
    /** Edge rings (their own feature, apart from jump rings) jump at the edge of the block you are on; edgeDistance shrinks the hitbox that is checked. */
    public boolean edgeRings = true;
    public double edgeDistance = 0.0;
    /** Edge rings jump on the last tick you still have ground (the longest jump); off: as soon as Edge distance says. */
    public boolean edgeLastTick = true;
    /** Config changes made once on load: 1 = Jump at the last tick switched on for configs saved before it was the default. */
    public int migrated = 0;
    /** Ticks after an edge ring jumped you before it can jump you again (landing back inside it re-arms it). */
    public int edgeRejumpDelay = 5;
    /** Edge rings are squares (the radius is half the side), drawn and checked as such. */
    public boolean squareEdgeRings = false;
    public boolean showRings = true;
    /** Ring line colours (RGB). */
    public int jumpRingColor = 0x55FFFF;
    public int bonzoRingColor = 0xFFAA00;
    public int edgeRingColor = 0x55FF55;
    public List<JumpRings.Ring> rings = new ArrayList<>();
    /** Ring sets: on, only rings in a set that is switched on work and show; off, every ring does. */
    public boolean ringSetsOn = true;
    /** Every ring set by name, in the order they were made ("main" is the one rings start in). */
    public List<String> ringSets = new ArrayList<>(List.of("main"));
    /** The ring sets switched off. */
    public List<String> ringSetsOff = new ArrayList<>();
    /** The ring set new rings go into. */
    public String ringSet = "main";
    /** The radius of rings the route recorder places. */
    public double recordRingSize = 1.0;
    /** Packet Safety HUD: what the client sends that an anticheat counts, and any 0-tick swap. */
    public boolean packetHud = false;
    /** Hide the Packet Safety HUD after 10 s with nothing to count. */
    public boolean packetHudHideQuiet = true;
    public int packetHudX = 4;
    public int packetHudY = 40;
    public float packetHudScale = 1.0F;

    // Misc, from SkyHanni (defaults as in SkyHanni). Positions: HudElements.UNSET is the element's default spot.
    /** Current Chat Display: which chat you are in, while the chat box is open. */
    public boolean currentChatDisplay = true;
    public int currentChatX = Integer.MIN_VALUE;
    public int currentChatY = Integer.MIN_VALUE;
    public float currentChatScale = 1.0F;
    /** The chat you were last in (ALL, PARTY, ...), kept across restarts as SkyHanni does; "" until known. */
    public String currentChat = "";
    /** Quiver Display: your selected arrow and how many are left. */
    public boolean quiverDisplay = true;
    public float quiverScale = 1.0F;
    /** /fs hud's grid (as in NoammAddons): on or off, and its step in GUI pixels (5 to 50). */
    public boolean hudGrid = false;
    public int hudGridSize = 10;
    /** ALWAYS, ONLY_BOW_INVENTORY or ONLY_BOW_HAND. */
    public String quiverWhenToShow = "ONLY_BOW_HAND";
    public int quiverX = Integer.MIN_VALUE;
    public int quiverY = Integer.MIN_VALUE;
    /** Low quiver notification: a title and a chat line when the arrows left reach lowQuiverAmount. */
    public boolean lowQuiverNotification = true;
    /** After a Dungeons or Kuudra run, a reminder about any arrow used in it that is low. */
    public boolean reminderAfterRun = true;
    public int lowQuiverAmount = 100;
    /** What the quiver last showed: the selected arrow, its colour code, and how many of each arrow. */
    public String quiverArrow = "";
    public String quiverArrowColour = "§f";
    public java.util.Map<String, Integer> quiverAmounts = new java.util.HashMap<>();
    /** Bonzo rings fire Auto Bonzo, so they need Auto Bonzo on as well. */
    public boolean bonzoRings = true;
    public boolean autoBonzo = true;
    /** Swap to the staff and back; off: only shoot while the staff is already in hand. */
    public boolean bonzoAutoSwap = true;
    /** After an auto swap, go back to the old slot; off: stay on the staff. */
    public boolean bonzoSwapBack = true;
    /** Ticks after the shot before swapping back from the staff (1 at the least: never the tick of the use). */
    public int bonzoSwapBackDelay = 1;
    /** AutoBonzo hotkey aim: a little ahead of your feet rather than straight down (90). */
    public float bonzoPitch = 75.0F;
    /** Extra ticks a bonzo ring starts the shot early, on top of the turn time (scaled by your speed). */
    public int bonzoEarlyTicks = 2;
    /** Ticks AutoBonzo takes to turn to the aim, and again to turn back (0 = instant snap). */
    public int bonzoTurnTicks = 8;
    /** Jump just before AutoBonzo fires (only when on the ground). */
    public boolean bonzoJump = true;

    // Dungeon features ported from kittycat 1.0.0 for 26.1.2 (CC0). Defaults match kittycat: everything off.
    public boolean leverTriggerbot = false;
    public boolean leverForGate = false;
    public boolean leverForDevice = false;

    public boolean relics = false;
    public boolean cauldronTriggerbot = false;
    public boolean relicRenderSpawnBox = false;

    public boolean terminals = false;
    public boolean terminalTriggerbot = false;
    public boolean terminalShowHitbox = false;

    // Dungeon Breaker: off by default; once on, its triggerbot and highlights both work.
    public boolean dungeonBreaker = false;
    public boolean dungeonBreakerTriggerbot = true;
    public boolean dungeonBreakerHighlight = true;
    /** Every Dungeon Breaker highlight drawn through walls (a block can also be set on its own in /fs blocks edit). */
    public boolean dungeonBreakerThroughWalls = false;
    /** Swap to the Dungeonbreaker when you look at a highlighted block (never in the tick of a click or mining). */
    public boolean dungeonBreakerAutoSwap = true;
    /** How far away, looking at a swap block, the auto swap already swaps. */
    public double dungeonBreakerSwapRange = 5.0;
    /** Ticks between the auto swap and the first left-click (1 at the least: never the same tick). */
    public int dungeonBreakerSwapDelay = 2;
    /** After the swap blocks are out of sight, swap back to the slot you came from. */
    public boolean dungeonBreakerSwapBack = true;
    /** Ticks without a swap block in sight before swapping back (1 at the least). */
    public int dungeonBreakerSwapBackDelay = 5;
    public List<DungeonBreaker.Block> dungeonBreakerBlocks = new ArrayList<>();

    // Superboom triggerbot: off by default; once on, the F7 gates and cracked walls are targets, marked blocks are not.
    public boolean superboom = false;
    public boolean superboomGates = true;
    public boolean superboomCrackedWalls = true;
    public boolean superboomMarked = false;
    /** Swap to the TNT and back; off: only fire while the TNT is already in hand. */
    public boolean superboomAutoSwap = true;
    /** After an auto swap, go back to the old slot; off: stay on the TNT. */
    public boolean superboomSwapBack = true;
    /** Ticks between the swap to the TNT and the left-click (1 at the least: never the same tick). */
    public int superboomSwapDelay = 2;
    public int superboomSwapBackDelay = 1;
    /** How many blocks from a target the block you look at may be (0: only the target itself). */
    public int superboomRange = 1;
    public List<Superboom.Spot> superboomBlocks = new ArrayList<>();

    /** Menu cards folded with a right-click: their options are hidden until the next right-click. */
    public List<String> collapsedFeatures = new ArrayList<>();

    // ZACA's Star Mob Highlighter, tracer part. Defaults match ZACA (feature and tracer on, tracers at 2 left).
    public boolean starMobHighlighter = true;
    public int starTracerAt = 2;
    public boolean starHealthColors = false;
    public boolean starDepthCheck = false;
    /** Tracer to a mini boss when the starred mobs left in the room are only mini bosses. */
    public boolean starMiniBossAlone = true;
    /** The FSM menu drawn bigger, at menuSize percent (snapped to sharp steps for your GUI scale). */
    public boolean menuSizeOn = false;
    public double menuSize = 150;
    /** Tracer line width; ZACA draws them at 2. */
    public float starTracerWidth = 2.0F;
    /** Tracer colour (RGB) while Health colours is off; ZACA's default is this orange. */
    public int starTracerColor = 0xFFAA00;

    public static void load() {
        if (Files.exists(FILE)) {
            try {
                FlawzerConfig loaded = (FlawzerConfig)GSON.fromJson(Files.readString(FILE), FlawzerConfig.class);
                if (loaded != null) {
                    INSTANCE = loaded;
                }
                if (INSTANCE.migrated < 1) {
                    // 0.56: edge rings jump on the last tick on the block by default (the very edge, at any speed).
                    INSTANCE.edgeLastTick = true;
                    INSTANCE.migrated = 1;
                }
            } catch (Exception var1) {
                FlawzerAddons.LOGGER.error("Failed to read config, using defaults", var1);
            }
        }

        save();
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(INSTANCE));
        } catch (IOException var1) {
            FlawzerAddons.LOGGER.error("Failed to save config", var1);
        }
    }
}
