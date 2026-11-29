// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.system;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.WindowTabScreen;
import meteordevelopment.meteorclient.utils.misc.NbtUtils;
import musheor.utils.hud.screen.CustomButtonManagerScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import static musheor.utils.system.MusheorSystem.Manager;

public class MusheorTab extends Tab {
    public MusheorTab() {
        super("Musheor");
    }

    @Override
    public TabScreen createScreen(GuiTheme theme) {
        return new MusheorScreen(theme, this);
    }

    @Override
    public boolean isScreen(Screen screen) {
        return screen instanceof MusheorScreen;
    }

    public static class MusheorScreen extends WindowTabScreen {
        public MusheorScreen(GuiTheme theme, Tab tab) {
            super(theme, tab);
        }

        @Override
        public void initWidgets() {
            add(theme.settings(MusheorSystem.get().getSettings())).expandX();
            if (musheor.compat.VersionHelper.get().supportsHudButtons())
                add(theme.button("Custom HUD Buttons")).widget().action = () ->
                    MinecraftClient.getInstance().setScreen(new CustomButtonManagerScreen(MinecraftClient.getInstance().currentScreen));
        }

        @Override
        public void tick() {
            if (Manager.update) {
                Manager.update = false;
                reload();
            }
        }

        @Override
        public boolean toClipboard() {
            return NbtUtils.toClipboard(MusheorSystem.get());
        }

        @Override
        public boolean fromClipboard() {
            return NbtUtils.fromClipboard(MusheorSystem.get());
        }
    }
}
