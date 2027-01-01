// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ItemIdCommand extends Command {

    private static final int DEFAULT_RANGE = 16;
    private static final int MAX_LISTED = 100;

    public ItemIdCommand() {
        super("itemid", "Lists the entity ids of all entities within a range of the player");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(context -> {
            list(DEFAULT_RANGE);
            return SINGLE_SUCCESS;
        });

        builder.then(argument("range", IntegerArgumentType.integer(1, 512)).executes(context -> {
            list(IntegerArgumentType.getInteger(context, "range"));
            return SINGLE_SUCCESS;
        }));
    }

    private void list(int range) {
        if (mc.level == null || mc.player == null) {
            error("You must be in a world.");
            return;
        }

        List<Entity> found = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player) continue;
            if (mc.player.distanceTo(entity) > range) continue;
            found.add(entity);
        }

        if (found.isEmpty()) {
            info("No entities found within §b%d§r blocks.", range);
            return;
        }

        found.sort(Comparator.comparingDouble(mc.player::distanceTo));

        info("Found §b%d§r entities within §b%d§r blocks:", found.size(), range);

        int listed = 0;
        for (Entity entity : found) {
            if (listed++ >= MAX_LISTED) {
                info("§7... and %d more (increase chat length or lower the range).", found.size() - MAX_LISTED);
                break;
            }

            info("§b%d§r - %s §7(%.1fm)", entity.getId(), describe(entity), mc.player.distanceTo(entity));
        }
    }

    private String describe(Entity entity) {
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().replace("minecraft:", "");

        if (entity instanceof Player player) {
            return type + " §a" + player.getName().getString();
        }

        if (entity instanceof ItemEntity item) {
            return type + " §a" + item.getItem().getCount() + "x "
                + BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString().replace("minecraft:", "");
        }

        String name = entity.getName().getString();
        if (entity.hasCustomName() || !name.equalsIgnoreCase(type.replace('_', ' '))) {
            return type + " §a" + name;
        }

        return type;
    }
}
