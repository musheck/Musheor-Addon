// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.manager.PongHold;
import net.minecraft.client.network.ClientCommonNetworkHandler;
import net.minecraft.network.packet.s2c.common.CommonPingS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link PongHold} defer the pong. Injected at the send rather than HEAD so it only ever runs on the
 * main thread, after forceMainThread has rescheduled the call.
 */
@Mixin(ClientCommonNetworkHandler.class)
public class MixinClientCommonNetworkHandler {
    @Inject(method = "onPing", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientCommonNetworkHandler;sendPacket(Lnet/minecraft/network/packet/Packet;)V"), cancellable = true)
    private void musheor$holdPong(CommonPingS2CPacket packet, CallbackInfo ci) {
        if (PongHold.hold(packet.getParameter())) ci.cancel();
    }
}
