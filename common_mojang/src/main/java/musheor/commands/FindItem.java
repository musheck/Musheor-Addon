// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static musheor.utils.WorldUtils.findAndPickupItem;

public class FindItem extends Command {

    public FindItem() {
        super("find", "Find and pickup specific items using Baritone.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(argument("item", ItemArgument.item(REGISTRY_ACCESS)).executes((context) -> {
            ItemStack stack = ItemArgument.getItem(context, "item").createItemStack(1);
            if (stack != null && stack.getItem() != Items.AIR) {
                findAndPickupItem(stack.getItem());
            }
            return SINGLE_SUCCESS;
        }));
    }
}
