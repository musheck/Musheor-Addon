// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.internal.RateController;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.modules.tech.ContainerTweaks.CTInstance;
import static musheor.modules.hud.HudInfoPlus.*;
import static musheor.utils.system.MusheorSystem.Manager;

@Mixin(ClientConnection.class)
public abstract class MixinClientConnection {
    @Inject(method = "send(Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void onSendPacket(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof ClickSlotC2SPacket
            || packet instanceof CreativeInventoryActionC2SPacket
            || packet instanceof ButtonClickC2SPacket) {

            // Cancel inventory packets that would exceed the limit
            if (CTInstance.isActive() && Manager.noPacketKick.get() && !RateController.canClickSlot()) {
                ci.cancel();
                return;
            }

            recordInventoryPacket();
        } if (packet instanceof PlayerInteractBlockC2SPacket) {
            recordInteractionPacket();
        }
        recordGeneralPacket();
    }
}
