// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.ItemStackArgumentType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import static musheor.utils.manager.InventoryManager.countItemsInInventory;

public class CountItems extends Command {

    public CountItems() {
        super("countItems", "Counts how many items a player has in the inventory (including shulker boxes)");
    }

    @Override
    public void build(LiteralArgumentBuilder<CommandSource> builder) {
        builder.then(argument("item", ItemStackArgumentType.itemStack(REGISTRY_ACCESS)).executes((context) -> {
            ItemStack stack = ItemStackArgumentType.getItemStackArgument(context, "item").createStack(1, false);
            if (stack != null && stack.getItem() != Items.AIR) {
                countItemsInInventory(stack.getItem());
                info("%s %s items found!", countItemsInInventory(stack.getItem()), stack.getItem().getName().getString());
            }
            return SINGLE_SUCCESS;
        }));
    }
}
