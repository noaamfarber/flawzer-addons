package dev.flawzer.addons;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FlawzerCommon implements ModInitializer {
    public static final String MOD_ID = "flawzer";
    public static final Logger LOGGER = LoggerFactory.getLogger("FSM");

    public void onInitialize() {
        LOGGER.info("FSM common init");
    }
}
