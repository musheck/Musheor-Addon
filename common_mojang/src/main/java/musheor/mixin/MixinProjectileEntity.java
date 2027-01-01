// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import net.minecraft.world.entity.EntityTypes;
import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.MoreTags;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
public class MixinProjectileEntity {
    @Inject(method = "recreateFromPacket", at = @At("TAIL"))
    private void cacheOwnerEntityId(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        if (((Projectile)(Object)this).getType() != EntityTypes.ENDER_PEARL) return;
        int ownerEntityId = packet.getData();
        if (ownerEntityId == 0) return;
        MoreTags module = Modules.get().get(MoreTags.class);
        if (module != null) { // always cache, even when inactive
            module.cachePendingOwnerEntityId(((Projectile)(Object)this).getId(), ownerEntityId);
        }
    }
}
