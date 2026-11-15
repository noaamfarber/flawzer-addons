package dev.flawzer.addons.mixin;

import dev.flawzer.addons.util.RotationUtils;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Advances Relic Look's rotation once per rendered frame, so the turn is as smooth as a mouse.
 * {@code render} takes (DeltaTracker, boolean) on 26.1/26.2 and nothing on 26.3; the handler declares no target
 * arguments, so the one name matches all three.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void flawzer$updateRotation(CallbackInfo ci) {
        RotationUtils.onFrame();
    }
}
