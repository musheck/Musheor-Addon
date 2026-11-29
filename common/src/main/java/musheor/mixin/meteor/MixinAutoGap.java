// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import meteordevelopment.meteorclient.systems.modules.player.AutoGap;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import net.minecraft.entity.effect.StatusEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static musheor.utils.Handlers.mc;

@Mixin(value = AutoGap.class, remap = false)
public abstract class MixinAutoGap {
    @Shadow private SettingGroup sgPotions;
    @Unique private Setting<Boolean> burnEat;

    // Run after AutoGap constructor to add our custom setting
    @Inject(method = "<init>", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        burnEat = sgPotions.add(new BoolSetting.Builder()
            .name("burning")
            .description("Eat if you are burning and don't have Fire Resistance.")
            .defaultValue(false)
            .build()
        );
    }

    // Inject into the return of shouldEatPotions()
    @Inject(method = "shouldEatPotions", at = @At("RETURN"), cancellable = true)
    private void onShouldEatPotions(CallbackInfoReturnable<Boolean> cir) {
        // If any earlier condition already returned true, keep it
        if (cir.getReturnValue()) return;

        if (!burnEat.get()) return;

        // If the player is burning and has no Fire Resistance
        if (mc.player != null
            && mc.player.isOnFire()
            && !mc.player.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)) {
            cir.setReturnValue(true);
        }
    }
}
