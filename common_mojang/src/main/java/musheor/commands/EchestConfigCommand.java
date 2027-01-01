// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import musheor.utils.hud.screen.EchestConfigScreen;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

public class EchestConfigCommand extends Command {
    private boolean open = false;
    private int tick = 0;

    public EchestConfigCommand() {
        super("erc", "Opens the echest-configuration screen");
        // Commands aren't subscribed to the event bus by default, so onTick would never fire
        // without this — and we need the tick delay to open after the chat screen closes.
        MeteorClient.EVENT_BUS.subscribe(this);
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes((context) -> {
            reset();
            return SINGLE_SUCCESS;
        });
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (open) {
            if (--tick == 0) {
                mc.execute(() -> mc.gui.setScreen(new EchestConfigScreen(null)));
                open = false;
            }
        }
    }

    private void reset() {
        open = true;
        tick = 2;
    }
}
