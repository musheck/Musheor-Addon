// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.internal.RateController;
import net.minecraft.network.Connection;
import net.minecraft.network.packet.c2s.play.*;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.modules.tech.ContainerTweaks.CTInstance;
import static musheor.modules.hud.HudInfoPlus.*;
import static musheor.utils.system.MusheorSystem.Manager;

@Mixin(Connection.class)
public abstract class MixinClientConnection {
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void onSendPacket(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof ServerboundContainerClickPacket
            || packet instanceof ServerboundSetCreativeModeSlotPacket
            || packet instanceof ServerboundContainerButtonClickPacket) {

            // Cancel inventory packets that would exceed the limit
            if (CTInstance.isActive() && Manager.noPacketKick.get() && !RateController.canClickSlot()) {
                ci.cancel();
                return;
            }

            recordInventoryPacket();
        } if (packet instanceof ServerboundUseItemOnPacket) {
            recordInteractionPacket();
        }
        recordGeneralPacket();
    }
}
