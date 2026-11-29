// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import net.minecraft.client.gui.screen.Screen;

/**
 * Pre-1.21.11 variant: uses the classic {@code mouseClicked(double, double, int)} input API.
 * v1_21_11 ships its own override of this class (see the build exclusion in v1_21_11/build.gradle).
 */
public class EchestConfigScreen extends EchestConfigScreenBase {
    public EchestConfigScreen(Screen parent) {
        super(parent);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (handleSlotClick(mouseX, mouseY, button)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (handleSlotClick(mouseX, mouseY, button)) return true;
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }
}
