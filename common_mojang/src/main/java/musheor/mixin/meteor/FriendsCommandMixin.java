// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.commands.arguments.FriendArgumentType;
import meteordevelopment.meteorclient.commands.commands.FriendsCommand;
import meteordevelopment.meteorclient.systems.friends.Friend;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FriendsCommand.class, remap = false)
public abstract class FriendsCommandMixin extends Command {
    protected FriendsCommandMixin(String name, String description, String... aliases) {
        super(name, description, aliases);
    }

    @Inject(method = "build", at = @At("HEAD"), cancellable = true)
    private void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder, CallbackInfo ci) {
        builder.then(literal("add")
            .then(argument("player", StringArgumentType.word())
                .executes(context -> {
                    String name = StringArgumentType.getString(context, "player");
                    Friend friend = new Friend(name);

                    if (Friends.get().add(friend)) {
                        ChatUtils.sendMsg(friend.hashCode(), ChatFormatting.GRAY, "Added (highlight)%s (default)to friends.".formatted(name));
                    } else {
                        error("Already friends with that player.");
                    }

                    return SINGLE_SUCCESS;
                })
            )
        );

        builder.then(literal("remove")
            .then(argument("friend", FriendArgumentType.create())
                .executes(context -> {
                    Friend friend = FriendArgumentType.get(context);
                    if (friend == null) {
                        error("Not friends with that player.");
                        return SINGLE_SUCCESS;
                    }

                    if (Friends.get().remove(friend)) {
                        ChatUtils.sendMsg(friend.hashCode(), ChatFormatting.GRAY, "Removed (highlight)%s (default)from friends.".formatted(friend.getName()));
                    } else {
                        error("Failed to remove that friend.");
                    }

                    return SINGLE_SUCCESS;
                })
            )
        );

        builder.then(literal("list").executes(context -> {
            info("--- Friends ((highlight)%s(default)) ---", Friends.get().count());
            Friends.get().forEach(f -> ChatUtils.info("(highlight)%s".formatted(f.getName())));
            return SINGLE_SUCCESS;
        }));

        ci.cancel();
    }
}
