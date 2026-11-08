package dev.flawzer.addons.feature;

import com.mojang.blaze3d.platform.InputConstants;
import dev.flawzer.addons.FlawzerAddons;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.compat.Compat;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Auto Bonzo: press the key and the mod switches to Bonzo's Staff, aims at the configured
 * pitch, uses it, then puts your slot and aim back.
 */
public final class AutoBonzo {
    private static final KeyMapping.Category CATEGORY =
        KeyMapping.Category.register(Identifier.fromNamespaceAndPath(FlawzerAddons.MOD_ID, "main"));
    private static KeyMapping key;

    /** 0 = idle, 1 = aimed and switched (use this tick), 2 = used (restore this tick). */
    private static int stage;
    private static int savedSlot;
    private static float savedPitch;

    private AutoBonzo() {}

    public static void register() {
        key = Compat.registerKey(new KeyMapping(
            "key.flawzer.auto_bonzo", InputConstants.KEY_B, CATEGORY));
    }

    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) {
            stage = 0;
            return;
        }

        switch (stage) {
            case 0 -> {
                while (key.consumeClick()) {
                    if (FlawzerConfig.INSTANCE.autoBonzo && Compat.screen(mc) == null) start(p);
                }
            }
            case 1 -> {
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
                stage = 2;
            }
            case 2 -> {
                p.getInventory().setSelectedSlot(savedSlot);
                p.setXRot(savedPitch);
                stage = 0;
            }
            default -> stage = 0;
        }
    }

    private static void start(LocalPlayer p) {
        int slot = findStaff(p);
        if (slot < 0) {
            Compat.actionBar(p, Component.literal("§c[Flawzer] No Bonzo's Staff in your hotbar"));
            return;
        }
        savedSlot = p.getInventory().getSelectedSlot();
        savedPitch = p.getXRot();
        p.getInventory().setSelectedSlot(slot);
        p.setXRot(FlawzerConfig.INSTANCE.bonzoPitch);
        stage = 1;
    }

    private static int findStaff(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getHoverName().getString().contains("Bonzo's Staff")) return i;
        }
        return -1;
    }
}
