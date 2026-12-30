// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.system.MutualManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerEntityMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void onGetSkinTextures(CallbackInfoReturnable<PlayerSkin> cir) {
        AbstractClientPlayer player = (AbstractClientPlayer) (Object) this;
        MutualManager m = MutualManager.getInstance();
        if (m.hasCape(player)) {
            PlayerSkin original = cir.getReturnValue();
            ClientAsset.Texture capeAsset = new ClientAsset.ResourceTexture(MutualManager.PLUS_CAPE, MutualManager.PLUS_CAPE);
            PlayerSkin modified = new PlayerSkin(
                original.body(),
                capeAsset,
                original.elytra(),
                original.model(),
                original.secure()
            );
            cir.setReturnValue(modified);
        }
    }
}
