package dev.flawzer.addons.feature;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.SkyblockState;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class InfoHud {
    private InfoHud() {
    }

    public static void register() {
        Compat.registerHud(Identifier.fromNamespaceAndPath("flawzer", "info_hud"), out -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            if (c.infoHud && !Compat.hudHidden(Minecraft.getInstance())) {
                if (!c.onlyOnSkyblock || SkyblockState.isOnSkyblock()) {
                    out.text("§bFlawzer Addons", c.hudX, c.hudY, -1);
                    if (SkyblockState.isInDungeon()) {
                        out.text("§7Dungeon: §e" + SkyblockState.getDungeonFloor(), c.hudX, c.hudY + 10, -1);
                    }
                }
            }
        });
    }
}
