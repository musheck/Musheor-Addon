// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import net.minecraft.command.CommandSource;
import net.minecraft.network.packet.c2s.play.*;
import meteordevelopment.meteorclient.commands.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.util.Hand;

public class TeleportConfirm extends Command {

    public TeleportConfirm() {
        super("teleportconfirm","Sends an Teleport Confirm packet with a specific id.");
    }

    @Override
    public void build(LiteralArgumentBuilder<CommandSource> builder) {
        builder.then(Command.argument("id", IntegerArgumentType.integer()).executes(context -> {
            Integer id = context.getArgument("id", Integer.class);
            info("teleporting with " + id);
            mc.player.networkHandler.sendPacket(new TeleportConfirmC2SPacket(id));
            mc.player.networkHandler.sendPacket(new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, 0, mc.player.getYaw(), mc.player.getPitch()));
            return Command.SINGLE_SUCCESS;
        }));
    }
}
