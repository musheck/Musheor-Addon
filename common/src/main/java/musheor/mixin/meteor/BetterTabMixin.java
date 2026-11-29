// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.render.BetterTab;
import musheor.accessor.BetterTabAccessor;
import musheor.utils.system.MusheorSystem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BetterTab.class, remap = false)
public abstract class BetterTabMixin implements BetterTabAccessor {
    @Final @Shadow private SettingGroup sgGeneral;
    @Unique private Setting<MusheorSystem.TabListMode> musheor$displayMode;
    @Unique private Setting<Double> musheor$scale;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        musheor$displayMode = sgGeneral.add(new EnumSetting.Builder<MusheorSystem.TabListMode>()
            .name("display-mode")
            .description("Display mode for tablist entries.")
            .defaultValue(MusheorSystem.TabListMode.All)
            .build()
        );

        // Continuous rather than stepped: vanilla's GUI scale is integer-only, and the whole point of
        // scaling the tab list separately is to land on the size the vanilla steps skip over.
        musheor$scale = sgGeneral.add(new DoubleSetting.Builder()
            .name("scale")
            .description("Size of the tab list, relative to the current GUI scale.")
            .defaultValue(1.0)
            .min(0.1)
            .sliderRange(0.25, 2.0)
            .build()
        );
    }

    @Override
    public Setting<MusheorSystem.TabListMode> musheor$getDisplayMode() {
        return musheor$displayMode;
    }

    @Override
    public Setting<Double> musheor$getScale() {
        return musheor$scale;
    }
}
