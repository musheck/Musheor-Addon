// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Formatting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static musheor.utils.system.MutualManager.mutualManager;

@Mixin(Entity.class)
public class MixinPlayerOutline {
    @Inject(method = "isGlowing", at = @At("HEAD"), cancellable = true)
    private void makeGlow(CallbackInfoReturnable<Boolean> cir) {
        Entity entity = (Entity)(Object)this;
        if (entity instanceof PlayerEntity player && mutualManager.shouldRender(player)) {
            if (mutualManager.shouldGlow(player) && !MinecraftClient.getInstance().options.hudHidden) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "getTeamColorValue", at = @At("HEAD"), cancellable = true)
    private void getTeamColorValue(CallbackInfoReturnable<Integer> cir) {
        Entity entity = (Entity)(Object)this;
        if (entity instanceof PlayerEntity player && mutualManager.shouldRender(player)) {
            if (mutualManager.isPost(player)) cir.setReturnValue(Formatting.GREEN.getColorValue());
            else if (mutualManager.isKek(player)) cir.setReturnValue(Formatting.AQUA.getColorValue());
            else if (mutualManager.isDevs(player)) cir.setReturnValue(Formatting.DARK_PURPLE.getColorValue());
        }
    }
}
