// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.compat.VersionHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;

public class ChangeSettingAction implements ButtonAction {
    public String moduleName;
    public String settingName;
    public String value;

    public ChangeSettingAction(String moduleName, String settingName, String value) {
        this.moduleName = moduleName;
        this.settingName = settingName;
        this.value = value;
    }

    @Override
    public void execute(AbstractContainerMenu handler) {
        var mod = Modules.get().get(moduleName);
        if (mod == null) return;

        mod.settings.forEach(group ->
            group.forEach(setting -> {
                if (setting.name.equalsIgnoreCase(settingName)) {
                    setting.parse(value);
                }
            })
        );
    }

    @Override
    public String getType() { return "change_setting"; }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", getType());
        tag.putString("module", moduleName);
        tag.putString("setting", settingName);
        tag.putString("value", value);
        return tag;
    }

    public static ChangeSettingAction fromTag(CompoundTag tag) {
        return new ChangeSettingAction(
            VersionHelper.get().getString(tag, "module"),
            VersionHelper.get().getString(tag, "setting"),
            VersionHelper.get().getString(tag, "value")
        );
    }
}
