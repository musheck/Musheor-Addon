// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import musheor.utils.hud.screen.CustomButtonManagerScreen;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.Minecraft;

public class HudEditorKeybind {
    private final Minecraft mc = Minecraft.getInstance();
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.gui.screen() != null) return;
        if (MusheorSystem.get().openEditor.get().isPressed()) mc.execute(() -> mc.gui.setScreen(new CustomButtonManagerScreen(mc.gui.screen())));
    }
}
