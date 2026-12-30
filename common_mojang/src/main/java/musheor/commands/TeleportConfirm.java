// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.packet.c2s.play.*;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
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
    public void build(LiteralArgumentBuilder<SharedSuggestionProvider> builder) {
        builder.then(Command.argument("id", IntegerArgumentType.integer()).executes(context -> {
            Integer id = context.getArgument("id", Integer.class);
            info("teleporting with " + id);
            mc.player.connection.send(new ServerboundAcceptTeleportationPacket(id));
            mc.player.connection.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, mc.player.getYRot(), mc.player.getXRot()));
            return Command.SINGLE_SUCCESS;
        }));
    }
}
