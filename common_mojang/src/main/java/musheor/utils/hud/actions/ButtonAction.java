// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import musheor.compat.VersionHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;

public interface ButtonAction {
    void execute(AbstractContainerMenu handler);
    String getType();
    CompoundTag toTag();

    static ButtonAction fromTag(CompoundTag tag) {
        if (!tag.contains("type")) return null;
        return switch (VersionHelper.get().getString(tag, "type")) {
            case "toggle_module"  -> ToggleModuleAction.fromTag(tag);
            case "send_message"   -> SendMessageAction.fromTag(tag);
            case "run_command"    -> RunCommandAction.fromTag(tag);
            case "change_setting" -> ChangeSettingAction.fromTag(tag);
            default               -> null;
        };
    }
}
