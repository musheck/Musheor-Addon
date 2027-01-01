// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.events.game.OpenScreenEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import meteordevelopment.meteorclient.systems.Systems;
import musheor.compat.VersionHelper;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.*;

import static musheor.utils.WorldUtils.getEuclideanDistance;

public class RestockConfig extends Command {

    // Storage: Item -> List of container positions
    private static final Map<Item, List<BlockPos>> restockingContainers = new HashMap<>();

    // Config mode state
    private static boolean configMode = false;
    private static Item configItem = null;

    // Auto mode state
    private static boolean autoMode = false;
    private static BlockPos autoLastInteractedPos = null;
    private static int autoScanTicksRemaining = -1;

    public RestockConfig() {
        super("rc", "Configure restocking container locations for items.", "rc");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        // .rc (no args) - exit auto mode
        builder.executes(this::executeExitAuto);

        // .restockingconfig auto
        builder.then(literal("auto")
            .executes(this::executeAddAuto)
        );

        // .restockingconfig add <item>
        builder.then(literal("add")
            .then(argument("item", ItemArgument.item(REGISTRY_ACCESS))
                .executes(this::executeAdd)
            )
        );

        // .restockingconfig clear
        builder.then(literal("clear")
            .executes(this::executeClear)
        );

        // .restockingconfig list
        builder.then(literal("list")
            .executes(this::executeList)
        );

        // .restockingconfig remove <item>
        builder.then(literal("remove")
            .then(argument("item", ItemArgument.item(REGISTRY_ACCESS))
                .executes(this::executeRemove)
            )
        );
    }

    // ==================== COMMAND EXECUTORS ====================

    private int executeExitAuto(CommandContext<ClientSuggestionProvider> context) {
        if (!autoMode) {
            info("Usage: .rc auto | add <item> | remove <item> | list | clear");
            return SINGLE_SUCCESS;
        }

        autoMode = false;
        autoLastInteractedPos = null;
        autoScanTicksRemaining = -1;

        if (MeteorClient.EVENT_BUS.isListening(AutoConfigListener.class)) {
            MeteorClient.EVENT_BUS.unsubscribe(AutoConfigListener.INSTANCE);
        }

        info("Exited auto config mode");
        return SINGLE_SUCCESS;
    }

    private int executeAddAuto(CommandContext<ClientSuggestionProvider> context) {
        autoMode = true;
        autoLastInteractedPos = null;
        autoScanTicksRemaining = -1;

        info("Auto config mode enabled");
        info("§7Open containers to automatically register their contents");
        info("§7Type .rc to exit");

        if (!MeteorClient.EVENT_BUS.isListening(AutoConfigListener.class)) {
            MeteorClient.EVENT_BUS.subscribe(AutoConfigListener.INSTANCE);
        }

        return SINGLE_SUCCESS;
    }

    private int executeAdd(CommandContext<ClientSuggestionProvider> context) {
        Item item = ItemArgument.getItem(context, "item").item().value();
        if (item == null || item == Items.AIR) {
            error("Invalid item: %s", item);
            return SINGLE_SUCCESS;
        }

        // Enter config mode
        configMode = true;
        configItem = item;

        info("Restocking config mode enabled for §b%s", getItemName(item));
        info("§7Right-click containers to add them");
        info("§7Esc to exit config mode");

        if (!MeteorClient.EVENT_BUS.isListening(RestockingConfigListener.class)) {
            MeteorClient.EVENT_BUS.subscribe(RestockingConfigListener.INSTANCE);
        }

        return SINGLE_SUCCESS;
    }

    private int executeClear(CommandContext<ClientSuggestionProvider> context) {
        int totalContainers = restockingContainers.values().stream()
            .mapToInt(List::size)
            .sum();

        restockingContainers.clear();
        save();

        info("Cleared all restocking containers (%d total)", totalContainers);
        return SINGLE_SUCCESS;
    }

    private int executeList(CommandContext<ClientSuggestionProvider> context) {
        if (restockingContainers.isEmpty()) {
            info("No restocking containers configured");
            return SINGLE_SUCCESS;
        }

        info("Restocking containers:");
        for (Map.Entry<Item, List<BlockPos>> entry : restockingContainers.entrySet()) {
            Item item = entry.getKey();
            List<BlockPos> positions = entry.getValue();

            info("§b%s§r (%d containers):", getItemName(item), positions.size());
            for (BlockPos pos : positions) {
                info("  - %s, blocks away", Math.ceil(getEuclideanDistance(mc.player.blockPosition(), pos)));
            }
        }

        return SINGLE_SUCCESS;
    }

    private int executeRemove(CommandContext<ClientSuggestionProvider> context) {
        Item item = ItemArgument.getItem(context, "item").item().value();
        if (item == null || item == Items.AIR) {
            error("Invalid item: %s", item);
            return SINGLE_SUCCESS;
        }

        List<BlockPos> removed = restockingContainers.remove(item);
        if (removed == null || removed.isEmpty()) {
            warning("No containers configured for %s", getItemName(item));
        } else {
            info("Removed %d containers for %s", removed.size(), getItemName(item));
            save();
        }

        return SINGLE_SUCCESS;
    }

    private Item parseItem(String itemName) {
        Identifier id = Identifier.tryParse(itemName);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            return BuiltInRegistries.ITEM.getValue(id);
        }

        id = Identifier.tryParse("minecraft:" + itemName);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            return BuiltInRegistries.ITEM.getValue(id);
        }

        return null;
    }

    public static String getItemName(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString().replace("minecraft:", "");
    }

    /**
     * Gets all container positions for a specific item.
     * @param item The item to find containers for
     * @return List of container positions, or empty list if none configured
     */
    public static List<BlockPos> getContainersForItem(Item item) {
        return restockingContainers.getOrDefault(item, new ArrayList<>());
    }

    /**
     * Gets the closest container position for a specific item.
     * @param item The item to find a container for
     * @param playerPos Current player position
     * @return Closest container position, or null if none configured
     */
    public static BlockPos getClosestContainer(Item item, BlockPos playerPos) {
        List<BlockPos> containers = getContainersForItem(item);
        if (containers.isEmpty()) return null;

        BlockPos closest = null;
        double closestDist = Double.MAX_VALUE;

        for (BlockPos containerPos : containers) {
            double dist = playerPos.distSqr(containerPos);
            if (dist < closestDist) {
                closestDist = dist;
                closest = containerPos;
            }
        }

        return closest;
    }

    /**
     * Checks if any containers are configured for an item.
     */
    public static boolean hasContainersForItem(Item item) {
        return restockingContainers.containsKey(item) &&
            !restockingContainers.get(item).isEmpty();
    }

    /**
     * Gets all configured items that have containers.
     */
    public static Set<Item> getConfiguredItems() {
        return restockingContainers.keySet();
    }

    // ==================== PERSISTENCE ====================

    private static void save() {
        Systems.get(MusheorSystem.class).save();
    }

    public static CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<Item, List<BlockPos>> entry : restockingContainers.entrySet()) {
            String key = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
            ListTag posList = new ListTag();
            for (BlockPos pos : entry.getValue()) {
                posList.add(LongTag.valueOf(pos.asLong()));
            }
            tag.put(key, posList);
        }
        return tag;
    }

    public static void fromTag(CompoundTag tag) {
        restockingContainers.clear();
        for (String key : tag.keySet()) {
            Identifier id = Identifier.tryParse(key);
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) continue;
            Item item = BuiltInRegistries.ITEM.getValue(id);
            ListTag posList = VersionHelper.get().getList(tag, key, 4);
            List<BlockPos> positions = new ArrayList<>();
            for (int i = 0; i < posList.size(); i++) {
                positions.add(BlockPos.of(((LongTag) posList.get(i)).longValue()));
            }
            restockingContainers.put(item, positions);
        }
    }

    // ==================== EVENT LISTENERS ====================

    private static class AutoConfigListener {
        private static final AutoConfigListener INSTANCE = new AutoConfigListener();

        @EventHandler(priority = EventPriority.HIGHEST)
        private void onInteractBlock(InteractBlockEvent event) {
            if (!autoMode) return;
            autoLastInteractedPos = event.result.getBlockPos();
            autoScanTicksRemaining = -1;
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        private void onOpenScreen(OpenScreenEvent event) {
            if (!autoMode || autoLastInteractedPos == null) return;
            if (event.screen == null) return;
            // Wait 4 ticks for server to send container contents
            autoScanTicksRemaining = 4;
        }

        @EventHandler
        private void onTick(TickEvent.Post event) {
            if (!autoMode || autoScanTicksRemaining < 0) return;

            if (autoScanTicksRemaining > 0) {
                autoScanTicksRemaining--;
                return;
            }

            // Time to scan
            autoScanTicksRemaining = -1;
            if (mc.player == null || mc.player.containerMenu == null || autoLastInteractedPos == null) return;

            AbstractContainerMenu handler = mc.player.containerMenu;
            Set<Item> foundItems = new HashSet<>();

            // Container slots are all slots minus the player inventory (last 36 slots)
            int containerSlotCount = handler.slots.size() - 36;
            if (containerSlotCount <= 0) return;

            for (int i = 0; i < containerSlotCount; i++) {
                Slot slot = handler.slots.get(i);
                ItemStack stack = slot.getItem();
                if (!stack.isEmpty() && stack.getItem() != Items.AIR) {
                    foundItems.add(stack.getItem());
                }
            }

            if (foundItems.isEmpty()) {
                ChatUtils.info("Container at §b%d %d %d§r is empty, skipping",
                    autoLastInteractedPos.getX(), autoLastInteractedPos.getY(), autoLastInteractedPos.getZ());
            } else {
                BlockPos pos = autoLastInteractedPos;
                for (Item item : foundItems) {
                    List<BlockPos> positions = restockingContainers.computeIfAbsent(item, k -> new ArrayList<>());
                    if (!positions.contains(pos)) {
                        positions.add(pos);
                    }
                }
                save();

                ChatUtils.info("Registered §b%d§r item(s) from container",
                    foundItems.size(), pos.getX(), pos.getY(), pos.getZ());
                for (Item item : foundItems) {
                    ChatUtils.info("  - §b%s", getItemName(item));
                }
            }

            autoLastInteractedPos = null;
        }
    }

    private static class RestockingConfigListener {
        private static final RestockingConfigListener INSTANCE = new RestockingConfigListener();

        @EventHandler(priority = EventPriority.HIGHEST)
        private void onInteractBlock(InteractBlockEvent event) {
            if (!configMode || configItem == null) return;

            BlockPos pos = event.result.getBlockPos();

            // Add container position for the configured item
            restockingContainers.computeIfAbsent(configItem, k -> new ArrayList<>())
                .add(pos);
            save();

            ChatUtils.info("Added container for §b%s",
                BuiltInRegistries.ITEM.getKey(configItem).toString());

            // Cancel the interaction so we don't actually open the container
            event.cancel();
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        private void onOpenScreen(OpenScreenEvent event) {
            if (!configMode) return;

            if (event.screen == null) return;
            exitConfigMode();
            event.cancel();
        }

        private void exitConfigMode() {
            configMode = false;
            Item item = configItem;
            configItem = null;

            int count = restockingContainers.getOrDefault(item, new ArrayList<>()).size();
            ChatUtils.info("Exited restocking config mode. Added §b%d§r containers for §b%s",
                count, getItemName(item));
        }
    }
}
