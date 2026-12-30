// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * 1.21.11 variant: input uses the new {@code Click}-based API. Only {@code mouseClicked} differs
 * from {@link EchestConfigScreenBase}; all rendering/hit-testing is shared with the common base.
 * The common {@code EchestConfigScreen} is excluded from this version's compile via build.gradle.
 */
public class EchestConfigScreen extends EchestConfigScreenBase {
    public EchestConfigScreen(Screen parent) {
        super(parent);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (handleSlotClick(click.x(), click.y(), click.button())) return true;
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (handleSlotClick(click.x(), click.y(), click.button())) return true;
        return super.mouseDragged(click, deltaX, deltaY);
    }
}
