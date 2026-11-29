// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.client.MinecraftClient;

import static musheor.utils.PlayerUtils.onChat;


public class Whisper extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    public final Setting<Integer> length = sgGeneral.add(new IntSetting.Builder()
        .name("anti-spam-length")
        .description("The length of the randomly generated message")
        .defaultValue(12)
        .min(1)
        .sliderRange(1, 31)
        .build()
    );

    private final Setting<String> PlayerIGN = settings.getDefaultGroup().add(new StringSetting.Builder()
        .name("username")
        .description("IGN of the player you want to send a message to.")
        .defaultValue("")
        .build()
    );

    public Whisper() {
        super(musheor.MAIN, "TPA",
            "Used for sending TP requests to stasis-bots");
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (this.isActive()) {
            onChat(PlayerIGN.get(), length.get());
            toggle();
        }
    }
}

