// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.CoordHider;
import net.minecraft.client.gui.hud.DebugHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(DebugHud.class)
public class DebugHudMixin {

    @Inject(method = "getLeftText", at = @At("RETURN"), cancellable = true)
    private void hideLeft(CallbackInfoReturnable<List<String>> cir) {
        CoordHider ch = Modules.get().get(CoordHider.class);
        if (ch == null || !ch.isActive()) return;

        List<String> filtered = new ArrayList<>(cir.getReturnValue());
        filtered.removeIf(line -> {
            if (line == null) return false;
            if (line.startsWith("XYZ:"))     return true;
            if (line.startsWith("Block:"))   return true;
            if (line.startsWith("Chunk:"))   return true;
            return false;
        });
        cir.setReturnValue(filtered);
    }

    @Inject(method = "getRightText", at = @At("RETURN"), cancellable = true)
    private void hideRight(CallbackInfoReturnable<List<String>> cir) {
        CoordHider ch = Modules.get().get(CoordHider.class);
        if (ch == null || !ch.isActive()) return;

        List<String> filtered = new ArrayList<>(cir.getReturnValue());
        filtered.removeIf(line -> {
            if (line == null) return false;
            if (line.contains("Targeted Block")) return true;
            if (line.contains("Targeted Fluid")) return true;
            return false;
        });
        cir.setReturnValue(filtered);
    }
}
