// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.commands.arguments.PlayerListEntryArgumentType;
import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.compat.VersionHelper;
import musheor.modules.tech.Whisper;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import static musheor.utils.PlayerUtils.onChat;

public class WhisperCommand extends Command {
    public static String name;

    public WhisperCommand() {
        super("tp", "Sends a random message to another player.");
    }

    static int length = Modules.get().get(Whisper.class).length.get();

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        // This branch runs when the player argument is provided
        builder.then(argument("player", PlayerListEntryArgumentType.create()).executes((context) -> {
            if (VersionHelper.get().getName(context) != null) {
                name = VersionHelper.get().getName(context);
            }
            length = Modules.get().get(Whisper.class).length.get();
            onChat(name, length);
            return SINGLE_SUCCESS;
        }));

        // This branch runs when NO argument is provided (making it optional)
        builder.executes((context) -> {
            length = Modules.get().get(Whisper.class).length.get();
            onChat(name, length);
            return SINGLE_SUCCESS;
        });
    }
}
