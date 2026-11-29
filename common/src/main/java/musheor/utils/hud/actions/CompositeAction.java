// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ScreenHandler;

import java.util.List;

/**
 * Chains multiple ButtonActions together so a single button can do
 * several things at once (e.g., toggle a module AND send a message).
 */
public class CompositeAction implements ButtonAction {
    private final List<ButtonAction> actions;

    public CompositeAction(List<ButtonAction> actions) {
        this.actions = actions;
    }

    @Override
    public void execute(ScreenHandler handler) {
        for (ButtonAction action : actions) {
            action.execute(handler);
        }
    }

    @Override
    public String getType() { return "composite"; }

    /**
     * CompositeAction is constructed at runtime from a CustomHudButton's
     * action list — it doesn't need its own NBT serialization.
     */
    @Override
    public NbtCompound toTag() {
        return new NbtCompound();
    }
}
