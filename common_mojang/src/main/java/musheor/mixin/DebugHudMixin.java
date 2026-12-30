// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.CoordHider;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/**
 * Removes the position lines from F3.
 * <p>
 * {@code extractLines} takes an extra argument on 26.3, so this modifies the list argument alone and
 * stays valid on both versions.
 */
@Mixin(DebugScreenOverlay.class)
public class DebugHudMixin {

    @ModifyVariable(method = "extractLines", at = @At("HEAD"), argsOnly = true)
    private List<String> musheor$filterCoords(List<String> text) {
        CoordHider ch = Modules.get().get(CoordHider.class);
        if (ch == null || !ch.isActive()) return text;

        // Both columns are filtered: F3 splits its lines between left and right depending on the enabled entries.
        return text.stream()
            .filter(line -> line == null || !(
                line.startsWith("XYZ:") ||
                line.startsWith("Block:") ||
                line.startsWith("Chunk:") ||
                line.contains("Targeted Block") ||
                line.contains("Targeted Fluid")
            ))
            .toList();
    }
}
