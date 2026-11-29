// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import musheor.utils.hud.screen.CustomButtonManagerScreen;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.MinecraftClient;

public class HudEditorKeybind {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.currentScreen != null) return;
        if (MusheorSystem.get().openEditor.get().isPressed()) mc.execute(() -> mc.setScreen(new CustomButtonManagerScreen(mc.currentScreen)));
    }
}
