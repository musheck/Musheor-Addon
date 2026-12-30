// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.KekMine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public class MixinClientPlayerInteractionManager {

    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void onAttackBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        KekMine kekMine = Modules.get().get(KekMine.class);
        if (kekMine.isActive() && !Minecraft.getInstance().player.isCreative() && kekMine.passesListFilter(pos)) {
            // Insta-mineable blocks are broken vanilla-style inside instantKekBlock (no fast-break packets);
            // only progressive breaks use KekMine's START-offset machinery. Under silent-swap the held item
            // isn't the tool, so vanilla's held-item canInstaBreak misses these — check our best tool too.
            if (KekMine.heldInstaBreaks(pos) || (kekMine.canSilentSwap() && KekMine.bestToolInstaBreaks(pos)))
                KekMine.instantKekBlock(pos);
            else kekMine.onStartBreakingBlock(pos);
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void onUpdateBlockBreakingProgress(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        KekMine kekMine = Modules.get().get(KekMine.class);
        if (kekMine.isActive() && !Minecraft.getInstance().player.isCreative() && kekMine.passesListFilter(pos)) {
            // Insta-mineable blocks are broken vanilla-style; only progressive breaks use KekMine. Under
            // silent-swap the held item isn't the tool, so also check our best tool for insta-breakability.
            if (KekMine.heldInstaBreaks(pos) || (kekMine.canSilentSwap() && KekMine.bestToolInstaBreaks(pos)))
                KekMine.instantKekBlock(pos);
            else kekMine.onStartBreakingBlock(pos);
            cir.setReturnValue(true);
        }
    }
}
