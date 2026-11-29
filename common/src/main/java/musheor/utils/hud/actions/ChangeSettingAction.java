// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.compat.VersionHelper;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ScreenHandler;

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
    public void execute(ScreenHandler handler) {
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
    public NbtCompound toTag() {
        NbtCompound tag = new NbtCompound();
        tag.putString("type", getType());
        tag.putString("module", moduleName);
        tag.putString("setting", settingName);
        tag.putString("value", value);
        return tag;
    }

    public static ChangeSettingAction fromTag(NbtCompound tag) {
        return new ChangeSettingAction(
            VersionHelper.get().getString(tag, "module"),
            VersionHelper.get().getString(tag, "setting"),
            VersionHelper.get().getString(tag, "value")
        );
    }
}
