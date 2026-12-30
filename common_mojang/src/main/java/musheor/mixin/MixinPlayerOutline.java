// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static musheor.utils.system.MutualManager.mutualManager;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

@Mixin(Entity.class)
public class MixinPlayerOutline {
    @Inject(method = "isCurrentlyGlowing", at = @At("HEAD"), cancellable = true)
    private void makeGlow(CallbackInfoReturnable<Boolean> cir) {
        Entity entity = (Entity)(Object)this;
        if (entity instanceof Player player && mutualManager.shouldRender(player)) {
            if (mutualManager.shouldGlow(player) && !Minecraft.getInstance().gui.hud.isHidden()) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void getTeamColorValue(CallbackInfoReturnable<Integer> cir) {
        Entity entity = (Entity)(Object)this;
        if (entity instanceof Player player && mutualManager.shouldRender(player)) {
            if (mutualManager.isPost(player)) cir.setReturnValue(0x55FF55);
            else if (mutualManager.isKek(player)) cir.setReturnValue(0x55FFFF);
            else if (mutualManager.isDevs(player)) cir.setReturnValue(0xAA00AA);
        }
    }
}
