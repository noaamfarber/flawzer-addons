package dev.flawzer.addons.mixin;

import dev.flawzer.addons.feature.visuals.PacketHud;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets the Packet Safety HUD count what the client sends. {@code send(Packet, ChannelFutureListener, boolean)} is the
 * overload the other two call (26.1.2, 26.2 and 26.3), so each packet passes here once. It only looks: the packet goes
 * on unchanged, and nothing is cancelled or sent.
 */
@Mixin(Connection.class)
public class ConnectionMixin {
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
        at = @At("HEAD"))
    private void flawzer$sent(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        PacketHud.onSent(packet);
    }
}
