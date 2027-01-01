// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import musheor.modules.automation.ReKit;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import java.util.List;

public class KitCommand extends Command {
    public KitCommand() {
        super("kit", "Manage ReKit loadouts. Usage: .kit create|load|delete|list [name]");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        // .kit create <name> — snapshot current inventory to a named kit file
        builder.then(literal("create")
            .then(argument("name", StringArgumentType.word())
                .executes(ctx -> {
                    String name = StringArgumentType.getString(ctx, "name");
                    Modules.get().get(ReKit.class).saveToJson(name);
                    return SINGLE_SUCCESS;
                })
            )
        );

        // .kit load <name> — set the active kit by name
        builder.then(literal("load")
            .then(argument("name", StringArgumentType.word())
                .executes(ctx -> {
                    String name = StringArgumentType.getString(ctx, "name");
                    ReKit rekit = Modules.get().get(ReKit.class);
                    if (!rekit.hasLoadout(name)) {
                        ChatUtils.error("Kit '§b" + name + "§c' not found. Use §b.kit create§c to save one.");
                        return SINGLE_SUCCESS;
                    }
                    rekit.loadout.set(name);
                    // Pre-load into cache so it's ready immediately
                    rekit.loadKit(name);
                    ChatUtils.info("Active kit set to '§b" + name + "§r'.");
                    return SINGLE_SUCCESS;
                })
            )
        );

        // .kit delete <name> — remove kit file and evict from cache
        builder.then(literal("delete")
            .then(argument("name", StringArgumentType.word())
                .executes(ctx -> {
                    String name = StringArgumentType.getString(ctx, "name");
                    Modules.get().get(ReKit.class).deleteLoadout(name);
                    return SINGLE_SUCCESS;
                })
            )
        );

        // .kit list — print all saved kit names
        builder.then(literal("list")
            .executes(ctx -> {
                List<String> kits = Modules.get().get(ReKit.class).listKits();
                if (kits.isEmpty()) {
                    ChatUtils.info("No kits saved.");
                } else {
                    ChatUtils.info("Saved kits: §b" + String.join("§r, §b", kits) + "§r");
                }
                return SINGLE_SUCCESS;
            })
        );
    }
}
