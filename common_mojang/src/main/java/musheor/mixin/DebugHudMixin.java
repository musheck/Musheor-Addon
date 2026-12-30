// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.CoordHider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * 1.21.11 version: getLeftText/getRightText were removed.
 * Instead, drawText(DrawContext, List<String>, boolean left) is called directly from render().
 */
@Mixin(DebugScreenOverlay.class)
public class DebugHudMixin {

    @Inject(method = "renderLines", at = @At("HEAD"))
    private void filterCoords(GuiGraphics context, List<String> text, boolean left, CallbackInfo ci) {
        CoordHider ch = Modules.get().get(CoordHider.class);
        if (ch == null || !ch.isActive()) return;

        if (left) {
            text.removeIf(line -> line != null && (
                line.startsWith("XYZ:") ||
                line.startsWith("Block:") ||
                line.startsWith("Chunk:")
            ));
        } else {
            text.removeIf(line -> line != null && (
                line.contains("Targeted Block") ||
                line.contains("Targeted Fluid")
            ));
        }
    }
}
