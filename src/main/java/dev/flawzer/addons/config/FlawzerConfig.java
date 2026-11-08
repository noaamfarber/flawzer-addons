package dev.flawzer.addons.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.flawzer.addons.FlawzerAddons;
import dev.flawzer.addons.feature.JumpRings;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Simple JSON config stored at config/flawzer.json. Add new options as public fields. */
public class FlawzerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("flawzer.json");

    public static FlawzerConfig INSTANCE = new FlawzerConfig();

    public boolean infoHud = true;
    public boolean onlyOnSkyblock = true;
    public int hudX = 4;
    public int hudY = 4;

    public boolean jumpRings = true;
    public boolean showRings = true;
    public List<JumpRings.Ring> rings = new ArrayList<>();

    public boolean autoBonzo = true;
    /** Pitch to aim at when using Bonzo's Staff: 90 = straight down. */
    public float bonzoPitch = 90f;

    public static void load() {
        if (Files.exists(FILE)) {
            try {
                FlawzerConfig loaded = GSON.fromJson(Files.readString(FILE), FlawzerConfig.class);
                if (loaded != null) INSTANCE = loaded;
            } catch (Exception e) {
                FlawzerAddons.LOGGER.error("Failed to read config, using defaults", e);
            }
        }
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(INSTANCE));
        } catch (IOException e) {
            FlawzerAddons.LOGGER.error("Failed to save config", e);
        }
    }
}
