// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.manager.PongHold;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link PongHold} defer the pong. Injected at the send rather than HEAD so it only ever runs on the
 * main thread, after forceMainThread has rescheduled the call.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public class MixinClientCommonNetworkHandler {
    @Inject(method = "handlePing", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"), cancellable = true)
    private void musheor$holdPong(ClientboundPingPacket packet, CallbackInfo ci) {
        if (PongHold.hold(packet.getId())) ci.cancel();
    }
}
