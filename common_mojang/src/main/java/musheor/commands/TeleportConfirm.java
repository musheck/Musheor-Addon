// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import musheor.compat.VersionHelper;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import meteordevelopment.meteorclient.commands.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

public class TeleportConfirm extends Command {

    public TeleportConfirm() {
        super("teleportconfirm","Sends an Teleport Confirm packet with a specific id.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(Command.argument("id", IntegerArgumentType.integer()).executes(context -> {
            Integer id = context.getArgument("id", Integer.class);
            info("teleporting with " + id);
            VersionHelper.get().sendTeleportConfirm(id);
            mc.player.connection.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, mc.player.getYRot(), mc.player.getXRot()));
            return Command.SINGLE_SUCCESS;
        }));
    }
}
