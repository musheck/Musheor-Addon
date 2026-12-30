// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static musheor.utils.manager.InventoryManager.countItemsInInventory;

public class CountItems extends Command {

    public CountItems() {
        super("countItems", "Counts how many items a player has in the inventory (including shulker boxes)");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(argument("item", ItemArgument.item(REGISTRY_ACCESS)).executes((context) -> {
            ItemStack stack = ItemArgument.getItem(context, "item").createItemStack(1);
            if (stack != null && stack.getItem() != Items.AIR) {
                countItemsInInventory(stack.getItem());
                info("%s %s items found!", countItemsInInventory(stack.getItem()), stack.getItem().getDefaultInstance().getItemName().getString());
            }
            return SINGLE_SUCCESS;
        }));
    }
}
