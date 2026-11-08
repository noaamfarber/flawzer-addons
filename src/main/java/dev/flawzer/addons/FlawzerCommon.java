package dev.flawzer.addons;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs on both the client and a dedicated server. Anything in here must not touch
 * client-only classes (net.minecraft.client.*, FlawzerAddons). Server-side features go here.
 */
public class FlawzerCommon implements ModInitializer {
    public static final String MOD_ID = "flawzer";
    public static final Logger LOGGER = LoggerFactory.getLogger("Flawzer Addons");

    @Override
    public void onInitialize() {
        LOGGER.info("Flawzer Addons common init");
    }
}
