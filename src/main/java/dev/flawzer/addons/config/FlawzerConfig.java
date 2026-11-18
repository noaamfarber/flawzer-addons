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
    /** Edge rings (their own feature, apart from jump rings) jump at the edge of the block you are on; edgeDistance shrinks the hitbox that is checked. */
    public boolean edgeRings = true;
    public double edgeDistance = 0.0;
    public boolean showRings = true;
    /** Ring line colours (RGB). */
    public int jumpRingColor = 0x55FFFF;
    public int bonzoRingColor = 0xFFAA00;
    public int edgeRingColor = 0x55FF55;
    public List<JumpRings.Ring> rings = new ArrayList<>();
    /** Bonzo rings fire Auto Bonzo, so they need Auto Bonzo on as well. */
    public boolean bonzoRings = true;
    public boolean autoBonzo = true;
    /** Swap to the staff and back; off: only shoot while the staff is already in hand. */
    public boolean bonzoAutoSwap = true;
    /** After an auto swap, go back to the old slot; off: stay on the staff. */
    public boolean bonzoSwapBack = true;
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
    /** Swap to the Dungeonbreaker when you look at a highlighted block (never in the tick of a click or mining). */
    public boolean dungeonBreakerAutoSwap = true;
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
    /** How many blocks from a target the block you look at may be (0: only the target itself). */
    public int superboomRange = 1;
    public List<Superboom.Spot> superboomBlocks = new ArrayList<>();

    /** Menu cards folded with a right-click: their options are hidden until the next right-click. */
    public List<String> collapsedFeatures = new ArrayList<>();

    // ZACA's Star Mob Highlighter, tracer part. Defaults match ZACA (feature and tracer on, tracers at 2 left).
    public boolean starMobHighlighter = true;
    public boolean starTracer = true;
    public int starTracerAt = 2;
    public boolean starHealthColors = false;
    public boolean starDepthCheck = false;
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
