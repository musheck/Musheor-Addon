// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;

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
    public void execute(AbstractContainerMenu handler) {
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
    public CompoundTag toTag() {
        return new CompoundTag();
    }
}
