// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.commands.arguments.PlayerListEntryArgumentType;
import musheor.compat.VersionHelper;
import musheor.utils.PearlStore;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

public class PearlStoreCommand extends Command {
    public PearlStoreCommand() {
        super("pearlstore", "Util command for Pearl Store");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(literal("clear")
            .executes(context -> {
                PearlStore.clearRecord();
                return SINGLE_SUCCESS;
            }));

        builder.then(literal("remove")
            .then(argument("player", PlayerListEntryArgumentType.create())
                .executes(context -> {
                    PearlStore.removeByOwner(VersionHelper.get().getName(context));
                    return SINGLE_SUCCESS;
                })
            )
        );
    }
}
