// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.compat.VersionHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;

public class ToggleModuleAction implements ButtonAction {
    public String moduleName;

    public ToggleModuleAction(String moduleName) {
        this.moduleName = moduleName;
    }

    @Override
    public void execute(AbstractContainerMenu handler) {
        var mod = Modules.get().get(moduleName);
        if (mod != null) mod.toggle();
    }

    @Override
    public String getType() { return "toggle_module"; }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", getType());
        tag.putString("module", moduleName);
        return tag;
    }

    public static ToggleModuleAction fromTag(CompoundTag tag) {
        return new ToggleModuleAction(VersionHelper.get().getString(tag, "module"));
    }
}
