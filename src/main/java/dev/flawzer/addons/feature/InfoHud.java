package dev.flawzer.addons.feature;

import dev.flawzer.addons.FlawzerAddons;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.SkyblockState;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Small text overlay: shows the mod is active and which dungeon floor you're in. */
public final class InfoHud {
    private InfoHud() {}

    public static void register() {
        Compat.registerHud(Identifier.fromNamespaceAndPath(FlawzerAddons.MOD_ID, "info_hud"), out -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            if (!c.infoHud || Compat.hudHidden(Minecraft.getInstance())) return;
            if (c.onlyOnSkyblock && !SkyblockState.isOnSkyblock()) return;

            out.text("§bFlawzer Addons", c.hudX, c.hudY, 0xFFFFFFFF);
            if (SkyblockState.isInDungeon()) {
                out.text("§7Dungeon: §e" + SkyblockState.getDungeonFloor(), c.hudX, c.hudY + 10, 0xFFFFFFFF);
            }
        });
    }
}
