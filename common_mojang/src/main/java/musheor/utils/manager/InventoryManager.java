// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils.manager;

import meteordevelopment.meteorclient.mixin.ContainerComponentAccessor;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import musheor.compat.VersionHelper;
import musheor.modules.automation.HighwayBuilder.BuildMode;
import musheor.modules.automation.HighwayBuilder.Mode;
import musheor.modules.automation.KekNuker;
import musheor.utils.internal.PathingHelper;
import musheor.musheor;
import musheor.utils.RestockType;
import musheor.utils.internal.EchestSlotConfig;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PlacementEngine;
import net.minecraft.block.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.item.*;
import net.minecraft.network.packet.c2s.play.*;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.Objects;

import static meteordevelopment.meteorclient.utils.Utils.hasEnchantments;
import static meteordevelopment.meteorclient.utils.Utils.random;
import static meteordevelopment.meteorclient.utils.player.PlayerUtils.isWithinReach;
import static musheor.modules.automation.ElytraTweakz.elytraTweakz;
import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.modules.features.KekMine.kekStance;
import static musheor.utils.PlayerUtils.*;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.system.MusheorSystem.debug;
import static net.minecraft.core.component.DataComponents.*;

public class InventoryManager extends Module {
    // 1. create/move util methods
    // TODO 2. create tasks for restocking
    // TODO 3. add executes for restocking
    // TODO 4. execute restocking in-game for testing
    // TODO 5. integrate system into paver

    private final SettingGroup sgItems = settings.createGroup("Items");
    private final SettingGroup sgShulkers = settings.createGroup("Shulkers");
    private final SettingGroup sgDelays = settings.createGroup("Delays");
    private static final Minecraft mc = Minecraft.getInstance();

    // Inventory manager variables
    private static int currentDelay;
    private static int delayAfterOpeningContainer;
    private static int delayBeforeOpeningContainer;
    private static int delayAfterRestocking;
    private static int delayAfterSwappingItem;
    public static BlockPos restockingStartPosition;
    private static BlockPos restockingCurrentPos;
    private static int delayAfterPlacingContainer;
    private static boolean hasInitializedRestocking;
    private static int currentSlotNumber = 0;
    public static boolean currentlyRestocking;
    public static boolean currentlyEchestFarming;
    private static boolean isBreakingRestockBlock;
    private static boolean placedContainer;
    private static boolean swappedContainer;
    public static boolean currentlyPostRestocking;
    private static int stacksStolen = 0;
    private static int stealingDelay = 0;
    private static boolean slotRecentlyMoved;
    public static int restockAmount;

    static int getToolRestockAmount;
    static int getFoodRestockAmount;
    static int getMaterialShulkerRestockAmount;
    static int getToolShulkerRestockAmount;

    public static InventoryManager INV;

    public final Setting<Integer> toolRestockAmount = sgItems.add(new IntSetting.Builder()
        .name("tool-restock-amount")
        .description("How many pickaxes should be taken on restock when the player runs out.")
        .defaultValue(1)
        .sliderRange(1, 20)
        .build());

    public final Setting<Integer> foodRestockAmount = sgItems.add(new IntSetting.Builder()
        .name("food-restock-amount")
        .description("How many stacks of food should be taken on restock when the player runs out.")
        .defaultValue(1)
        .sliderRange(1, 10)
        .build());

    public final Setting<Integer> materialShulkerRestockAmount = sgShulkers.add(new IntSetting.Builder()
        .name("material-shulker-restock-amount")
        .description("How many shulkers of pavement materials should be taken when performing an enderchest restock.")
        .defaultValue(1)
        .sliderRange(1, 20)
        .build());

    public final Setting<Integer> toolShulkerRestockAmount = sgShulkers.add(new IntSetting.Builder()
        .name("tool-shulker-restock-amount")
        .description("How many shulkers of pickaxes should be taken when performing an enderchest restock.")
        .defaultValue(1)
        .sliderRange(1, 10)
        .build());

    public final Setting<Integer> delayBetweenStealingSlotsSetting = sgDelays.add(new IntSetting.Builder()
        .name("stealing-delay")
        .description("Ticks to wait between stealing slots from a container. 0 steals every matching slot in a single tick.")
        .defaultValue(1)
        .min(0)
        .sliderRange(0, 20)
        .build());

    public final Setting<Integer> delayAfterPlacingContainerSetting = sgDelays.add(new IntSetting.Builder()
        .name("delay-after-placing-container")
        .description("Time the player should wait before placing a container in ticks")
        .defaultValue(5)
        .sliderRange(1, 20)
        .build());

    public final Setting<Integer> delayBeforeOpeningContainerSetting = sgDelays.add(new IntSetting.Builder()
        .name("delay-before-opening-container")
        .description("Time the player should wait before opening a container in ticks")
        .defaultValue(5)
        .sliderRange(1, 20)
        .build());

    public final Setting<Integer> delayAfterOpeningContainerSetting = sgDelays.add(new IntSetting.Builder()
        .name("delay-after-opening-container")
        .description("Time the player should wait after opening a container in ticks")
        .defaultValue(5)
        .sliderRange(1, 20)
        .build());

    public final Setting<Integer> delayAfterSwappingItemSetting = sgDelays.add(new IntSetting.Builder()
        .name("delay-after-swapping-item")
        .description("Time the player should wait before it attempts to swap items")
        .defaultValue(5)
        .sliderRange(1, 20)
        .build());

    public final Setting<Integer> delayAfterRestockingSetting = sgDelays.add(new IntSetting.Builder()
        .name("delay-after-restocking")
        .description("Time the player should wait completing the restocking process")
        .defaultValue(10)
        .sliderRange(1, 20)
        .build());

    public InventoryManager() {
        super(musheor.AUTOMATION, "inventory-manager",
            "Manager module for inventory related stuff");
        INV = this;
    }

    public static void getRestockingVariables() {
        delayAfterPlacingContainer = INV.delayAfterPlacingContainerSetting.get();
        delayBeforeOpeningContainer = INV.delayBeforeOpeningContainerSetting.get();
        delayAfterOpeningContainer = INV.delayAfterOpeningContainerSetting.get();
        delayAfterSwappingItem = INV.delayAfterSwappingItemSetting.get();
        delayAfterRestocking = INV.delayAfterRestockingSetting.get();

        getMaterialShulkerRestockAmount = INV.materialShulkerRestockAmount.get();
        getToolShulkerRestockAmount = INV.toolShulkerRestockAmount.get();
        getToolRestockAmount = INV.toolRestockAmount.get();
        getFoodRestockAmount = INV.foodRestockAmount.get();

    }

    public static void resetRestockingVariables(boolean handlePostRestocking) {
        HighwayState state = HighwayState.get();
        getRestockingVariables();
        currentlyPostRestocking = false;
        state.setItemRestocking(false);
        state.setShulkerRestocking(false);
        swappedContainer = false;
        placedContainer = false;
        stacksStolen = 0;
        currentSlotNumber = 0;
        hasInitializedRestocking = false;
        stealingDelay = 0;
        restockingStartPosition = null;
        currentlyRestocking = false;
        state.setHasSwitchedToFirstSlot(false);
        state.setRestockingType(null);
        restockAmount = 0;
        state.setPostRestocking(false);
        currentDelay = 0;

        if (handlePostRestocking) {
            currentlyPostRestocking = true;
            state.setPostRestocking(true);
        }
    }

    public static void verifyRestockingType() {
        HighwayState state = HighwayState.get();
        if (HWB.mode.get() == Mode.Manual) return;
        if (getHighwayMode() == BuildMode.Pave) {

            // RestockConfig tool shulker from the enderchest
            if (getAllowShulkerRestocking() && getAllowToolShulkerRestocking() && checkInventoryForItemTypeInShulker(TOOL) == null && countUsablePickaxes(false) == 0) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.PICKAXE_NON_SILK);
                restockAmount = getToolShulkerRestockAmount;
                state.setShulkerRestocking(true);
                debug("Tool shulker restocking process started");
                return;
            }

            // RestockConfig pavement block or echest shulker from the enderchest
            if (getAllowShulkerRestocking() && getAllowEchestShulkerRestocking()
                && (checkInventoryForItemInShulker(Items.ENDER_CHEST) == null
                && checkInventoryForItemInShulker(getPavementBlock().asItem()) == null)) {

                currentlyRestocking = true;

                state.setRestockingType(RestockType.PAVEMENT);
                restockAmount = getMaterialShulkerRestockAmount;
                state.setShulkerRestocking(true);
                debug("Echest shulker restocking process started");
                return;
            }

            // RestockConfig pavement block or echest from shulker
            if (getAllowItemRestocking() && (countNormalItems(getPavementBlock().asItem()) <= 8 && countNormalItems(Items.ENDER_CHEST) <= 8) && (checkInventoryForItemInShulker(Items.ENDER_CHEST) != null || checkInventoryForItemInShulker(getPavementBlock().asItem()) != null)) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.PAVEMENT);
                restockAmount = countEmptySlots() / 2;
                state.setItemRestocking(true);
                debug("Material restocking process started");
                return;
            }

            // RestockConfig pickaxes from shulker
            if (getAllowItemRestocking() && (checkInventoryForItemTypeInShulker(TOOL) != null) && countUsablePickaxes(false) < 1) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.PICKAXE_NON_SILK);
                restockAmount = getToolRestockAmount;
                state.setItemRestocking(true);
                debug("Pickaxe restocking process started");
                return;
            }

            // RestockConfig food from shulker
            if (getAllowItemRestocking() && !hasFoodInInventory() && (checkInventoryForItemTypeInShulker(FOOD) != null)) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.FOOD);
                restockAmount = getFoodRestockAmount;
                state.setItemRestocking(true);
                debug("Food restocking process started");
                return;
            }
        }
        if (getHighwayMode() == BuildMode.Tunnel) {
            if (getAllowShulkerRestocking() && getAllowToolShulkerRestocking() && checkInventoryForItemTypeInShulker(TOOL) == null && countUsablePickaxes(true) == 0) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.PICKAXE_SILK);
                restockAmount = getToolShulkerRestockAmount;
                state.setShulkerRestocking(true);
                debug("Tool shulker restocking process started");
                return;
            }

            if (getAllowItemRestocking() && checkInventoryForItemTypeInShulker(TOOL) != null && countUsablePickaxes(true) == 0) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.PICKAXE_SILK);
                restockAmount = getToolShulkerRestockAmount;
                state.setItemRestocking(true);
                debug("Tool restocking process started");
                return;
            }

            if (getAllowItemRestocking() && !hasFoodInInventory()) {
                currentlyRestocking = true;
                state.setRestockingType(RestockType.FOOD);
                restockAmount = getFoodRestockAmount;
                state.setItemRestocking(true);
                debug("Food restocking process started");
                return;
            }
        }
    }

    private static boolean isValidContainer(BlockPos pos) {
        Block block = mc.level.getBlockState(pos).getBlock();
        return block instanceof ChestBlock ||
            block instanceof ShulkerBoxBlock ||
            block instanceof BarrelBlock ||
            block instanceof net.minecraft.world.level.block.HopperBlock ||
            block instanceof net.minecraft.world.level.block.DispenserBlock ||
            block instanceof net.minecraft.world.level.block.DropperBlock;
    }

    public static boolean isContainerOpen() {
        if (mc.player == null) return false;

        AbstractContainerMenu handler = mc.player.containerMenu;

        // Check for various container types
        return handler instanceof ChestMenu ||
            handler instanceof ShulkerBoxMenu;
    }

    public static boolean openContainer(BlockPos pos) {
        if (mc.player == null || mc.level == null) return false;

        if (!isValidContainer(pos)) {
            return false;
        }

        if (isContainerOpen()) {
            return true;
        }

        Vec3 hitVec = Vec3.atCenterOf(pos);
        lookAtBlock(pos);
        BlockHitResult hitResult = new BlockHitResult(hitVec, Direction.UP, pos, false);

        sendSequencedInteractionPacket(hitResult);
        return false;
    }

    public static void sendSequencedInteractionPacket(BlockHitResult bhr) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        mc.gameMode.startPrediction(mc.level, (sequence) ->
            new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, bhr, sequence));
    }

    public static boolean isItemNotBrokenTool(ItemStack stack) {
        return stack.getMaxDamage() - stack.getDamageValue() > kekStance.minToolDurability.get();
    }

    public static void moveItemToHotbar(Item item) {
        int slot = 0;
        for (int i = 9; i < mc.player.getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() == item) {
                slot = i;
                break;
            }
        }
        if (slot != 0) {
            InvUtils.move().from(slot).to(findEmptyHotbarSlot());
        }
    }

    public static int moveItemstackToHotbar(ItemStack stack) {
        int dest = findEmptyHotbarSlot();
        InvUtils.move().from(mc.player.getInventory().findSlotMatchingItem(stack)).to(dest);
        return dest;
    }

    public static void selectHotbarSlot(int slot) {
        if (mc.player == null || mc.getConnection() == null) return;

        // Clamp the slot between 0 and 8 (valid hotbar range)
        slot = Math.max(0, Math.min(8, slot));

        if (mc.player.getInventory().selected == slot) return; // already selected

        mc.player.getInventory().selected = slot;
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
    }

    public static int findEmptyHotbarSlot() {
        if (mc.player == null) return 8;

        for(int i = 0; i <= 8; i++) {
            ItemStack current = mc.player.getInventory().getItem(i);
            if (current.isEmpty()) return i;
        }
        return random(1, 7);
    }

    public static int findEmptyInventorySlot() {
        if (mc.player == null) return 35;

        for (int i = 9; i < 36; i++) {
            ItemStack current = mc.player.getInventory().getItem(i);
            if (current.isEmpty()) return i;
        }
        return random(9, 35);
    }

    public static boolean silentSwap(int slot, Runnable action) {
        if (mc.player == null || action == null) return false;
        if (slot < 0 || slot > 35) return false;
        boolean swapped = swapToSelected(slot);
        try {
            action.run();
            return true;
        } finally {
            if (swapped) swapToSelected(slot);
        }
    }

    public static boolean swapToSelected(int slot) {
        int currentSlot = mc.player.getInventory().selected;
        if (slot == currentSlot) return false;
        int screenSlot = convertToScreenSlot(slot);
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,
            screenSlot, currentSlot,
            ClickType.SWAP, mc.player
        );
        debug("Swapped slot %d to selected in screen %s with ID: %d", slot, mc.player.containerMenu.toString(), mc.player.containerMenu.containerId);
        return true;
    }

    public static int convertToScreenSlot(int slot) {
        if (slot >= 0 && slot <= 8) return 36+ slot;
        return slot;
    }

    public static int getHotbarSlotWithItem(Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() == item) return i;
        }
        return -1;
    }

    public static int getSlotWithItem(Item item) {
        for (int i = 0; i < Objects.requireNonNull(mc.player).getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() == item) return i;
        }
        return -1;
    }

    public static int getSlotWithElytra() {
        for (int i = 0; i < Objects.requireNonNull(mc.player).getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() == Items.ELYTRA && stack.getMaxDamage() - stack.getDamageValue() > elytraTweakz.durabilityThreshold.get()) return i;
        }
        return -1;
    }

    public static int getSlotWithChestplate() {
        if (mc.player == null) return -1;
        Inventory inventory = mc.player.getInventory();

        for (int i = 0; i < inventory.items.size(); i++) {
            ItemStack stack = inventory.getItem(i);
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);

            if (equippable != null && equippable.slot() == EquipmentSlot.CHEST && !stack.is(Items.ELYTRA)) {
                return i;
            }
        }
        return -1;
    }

    public static void dropItem(int slot, boolean entireStack) {
        if (mc.player == null || mc.getConnection() == null) return;

        mc.gameMode.handleInventoryMouseClick(
            mc.player.containerMenu.containerId,
            convertToScreenSlot(slot),
            entireStack ? 1 : 0,
            ClickType.THROW,
            mc.player
        );
    }

    public static void chestSwap() {
        ItemStack currentItem = mc.player.getItemBySlot(EquipmentSlot.CHEST);
        if (currentItem.has(DataComponents.GLIDER)) {
            int chest = getSlotWithChestplate();
            InvUtils.move().from(chest).toArmor(2);
        } else if (currentItem.has(DataComponents.EQUIPPABLE) && currentItem.get(DataComponents.EQUIPPABLE).slot().getIndex() == EquipmentSlot.CHEST.getIndex()) {
            int elytra = getSlotWithElytra();
            InvUtils.move().from(elytra).toArmor(2);
        } else {
            int elytra = getSlotWithElytra();
            InvUtils.move().from(elytra).toArmor(2);
        }
    }

    public static ItemStack checkInventoryForItem(Item item) {
        for (int i = 0; i < Objects.requireNonNull(mc.player).getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);

            if (stack.getItem() == item) return stack;
        }
        return null;
    }

    public static int countItemsInShulker(ItemStack shulker, Item item) {
        ItemStack[] containerItems = new ItemStack[27];
        Utils.getItemsInContainerItem(shulker, containerItems);
        int count = 0;

        for (ItemStack stack : containerItems) {
            if (!stack.isEmpty() && stack.getItem() == item) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static int countItemsOfTypeInShulker(ItemStack shulker, DataComponentType<?> component) {
        ItemStack[] containerItems = new ItemStack[27];
        Utils.getItemsInContainerItem(shulker, containerItems);
        int count = 0;

        for (ItemStack stack : containerItems) {
            if (!stack.isEmpty() && stack.getComponents().has(component)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static int countNormalItems(Item item) {
        int count = 0;
        for (int i = 0; i < mc.player.getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                if (stack.getItem() == item) {
                    count += stack.getCount();
                }
            }
        }
        return count;
    }

    public static int countItemsInInventory(Item item) {
        int count = 0;
        for (int i = 0; i < mc.player.getInventory().items.size(); i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);
            if (!itemStack.isEmpty()) {
                if (itemStack.getItem() instanceof BlockItem && ((BlockItem) itemStack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                    count += countItemsInShulker(itemStack, item);
                }
                if (itemStack.getItem() == item) {
                    count += itemStack.getCount();
                }
            }
        }
        return count;
    }

    public static ItemStack checkInventoryForItemInShulker(Item item) {
        for (int i = 0; i < Objects.requireNonNull(mc.player).getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);

            if (stack.getItem() instanceof BlockItem && ((BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                if (checkShulkerForItem(stack, item)) {
                    return stack;
                }
            }
        }
        return null;
    }

    public static ItemStack findShulkerWithLeastItems(Item item) {
        int count = 0;
        int least = 1729;
        ItemStack stack = null;
        for(int i = 0; i < Objects.requireNonNull(mc.player).getInventory().getContainerSize(); i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);

            if (itemStack.getItem() instanceof BlockItem && ((BlockItem) itemStack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                count = countItemsInShulker(itemStack, item);
                if (least > count && count > 0) {
                    least = count;
                    stack = itemStack;
                }
            }
        }
        return stack;
    }

    public static ItemStack findShulkerWithLeastItemsOfType(DataComponentType<?> component) {
        int count = 0;
        int least = 99;
        ItemStack stack = null;
        for(int i = 0; i < Objects.requireNonNull(mc.player).getInventory().getContainerSize(); i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);

            if (itemStack.getItem() instanceof BlockItem && ((BlockItem) itemStack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                count = countItemsOfTypeInShulker(itemStack, component);
                if (least > count && count > 0) {
                    least = count;
                    stack = itemStack;
                }
            }
        }
        return stack;
    }

    public static ItemStack checkInventoryForItemTypeInShulker(DataComponentType<?> component) {
        for (int i = 0; i< Objects.requireNonNull(mc.player).getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);

            if (stack.getItem() instanceof BlockItem && ((BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                if (checkShulkerForItemType(stack, component)) {
                    return stack;
                }
            }
        }
        return null;
    }

    public static boolean checkShulkerForItemType(ItemStack shulker, DataComponentType<?> component) {
        ItemStack[] containerItems = new ItemStack[27];
        Utils.getItemsInContainerItem(shulker, containerItems);

        for (ItemStack stack : containerItems) {
            if (!stack.isEmpty() && stack.getComponents().has(component)) {
                if (component == TOOL) {
                    if (stack.getMaxDamage() - stack.getDamageValue() > 50) {
                        return true;
                    }
                } else return true;
            }
        }
        return false;
    }

    public static boolean checkShulkerForItem(ItemStack shulker, Item targetItem) {
        ItemStack[] containerItems = new ItemStack[27];
        Utils.getItemsInContainerItem(shulker, containerItems);

        for (ItemStack stack : containerItems) {
            if (!stack.isEmpty() && stack.getItem() == targetItem) {
                if (VersionHelper.get().isPickaxe(stack)) {
                    if (stack.getMaxDamage() - stack.getDamageValue() > 50) return true;
                } else return true;
            }
        }
        return false;
    }

    public static boolean checkIfEmptyShulker(ItemStack shulker) {
        DataComponentMap components = shulker.getComponents();

        if (components.has(DataComponents.CONTAINER)) {
            ContainerComponentAccessor container = ((ContainerComponentAccessor) (Object) components.get(DataComponents.CONTAINER));
            if (container != null) {
                // Iterate over each stack in the container
                for (ItemStack stack : VersionHelper.get().getStacks(container)) {
                    if (!stack.isEmpty()) {
                        return false; // If any stack is not empty, return false
                    }
                }
            }
            return true; // If all stacks are empty, return true
        }
        return false; // If no container component is present, it's not a valid shulker box
    }

    public static void switchToItem(Item item) {
        switchToItem(item, false);
    }

    /**
     * Selects {@code item} in the hotbar.
     *
     * <p>When {@code silent} is true the slot we came from is remembered, so a following
     * {@link InvUtils#swapBack()} restores it inside the same tick — this is what makes silent-place
     * work, and it mirrors meteor's own swap-back handling in {@code BlockUtils.place}.
     * A non-silent swap wipes that memory ({@code previousSlot = -1}) and the selection sticks,
     * so calling this without {@code silent} before a placement makes the swap permanently visible.
     */
    public static void switchToItem(Item item, boolean silent) {
        assert mc.player != null;
        FindItemResult result = InvUtils.findInHotbar(itemStack -> itemStack.getItem() == item);
        if (result.found()) {
            InvUtils.swap(result.slot(), silent);
        } else {
            moveItemToHotbar(item);
        }
        debug("Swapping to %s", BuiltInRegistries.ITEM.getKey(item.asItem()).toString());
    }

    /**
     * Gets {@code item} into the main hand ready for a placement this tick, honouring silent-place.
     *
     * @return true when the item is in hand and the caller may place immediately; false when the caller
     *         should wait a tick — either because the swap is visible (and needs to settle server-side)
     *         or because the item had to be pulled out of the main inventory first.
     */
    public static boolean prepareForPlacement(Item item) {
        assert mc.player != null;
        if (mc.player.getMainHandItem().getItem() == item) return true;

        boolean silent = Manager.silentPlace.get();
        switchToItem(item, silent);

        return silent && mc.player.getMainHandItem().getItem() == item;
    }

    public static void switchToPickaxe(boolean silkTouch) {
        assert mc.player != null;
        double bestScore = -1;
        int bestSlot = -1;

        for (int i = 0; i < 9; i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);
            if (hasEnchantments(itemStack, Enchantments.SILK_TOUCH) && silkTouch) continue;
            double score = itemStack.getDestroySpeed(Blocks.ENDER_CHEST.defaultBlockState());
            if (score > bestScore) {bestScore = score; bestSlot = i;}
        }
        if (bestSlot != -1) InvUtils.swap(bestSlot, false);
    }

    public static ItemStack getBestToolStack(BlockState state) {
        if (mc.player == null) return ItemStack.EMPTY;
        ItemStack bestStack = mc.player.getMainHandItem();
        float bestSpeed = 1.0f;
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (kekStance.preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestStack = stack;
            }
        }
        return bestStack;
    }

    public static void switchToBestTool(BlockPos blockPos) {
        assert mc.level != null && mc.player != null && blockPos != null;

        BlockState state = mc.level.getBlockState(blockPos);
        float bestSpeed = 1.0f;
        int bestSlot = -1;

        // Check hotbar for best tool and swap
        for (int i = 0; i < 9; i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);
            if (!itemStack.isEmpty()) {
                if (kekStance.preventToolBreaking.get() && !isItemNotBrokenTool(itemStack)) continue;
                float speed = itemStack.getDestroySpeed(state);
                if (speed > bestSpeed && itemStack.isCorrectToolForDrops(state)) {
                    bestSpeed = speed;
                    bestSlot = i;
                }
            }
        }
        // if tool is in the hotbar, swap to it
        if (bestSlot != -1) {
            mc.player.getInventory().selected = bestSlot;
        } else {
            // if the pickaxe in our main hand is broken, move it to inventory so we cannot use this
            if (VersionHelper.get().isTool(mc.player.getMainHandItem())
            && !isItemNotBrokenTool(mc.player.getMainHandItem())) {
                InvUtils.move().from(mc.player.getInventory().selected).to(findEmptyInventorySlot());
            } else {
                // check the main inventory (slots 9..35 only — never armor/offhand) for a new non-broken tool
                for (int i = 9; i < mc.player.getInventory().items.size(); i++) {
                    ItemStack itemStack = mc.player.getInventory().getItem(i);
                    if (!itemStack.isEmpty()) {
                        if (kekStance.preventToolBreaking.get() && !isItemNotBrokenTool(itemStack)) continue;
                        float speed = itemStack.getDestroySpeed(state);
                        if (speed > bestSpeed && itemStack.isCorrectToolForDrops(state)) {
                            bestSpeed = speed;
                            bestSlot = i;
                        }
                    }
                }
                if (bestSlot != -1) {
                    // move the tool into the hotbar and select ITS hotbar destination — not the inventory
                    // index, which would push selectedSlot out of the valid 0-8 range and crash later reads.
                    int hotbarSlot = moveItemstackToHotbar(mc.player.getInventory().getItem(bestSlot));
                    mc.player.getInventory().selected = Math.max(0, Math.min(8, hotbarSlot));
                }
            }
        }
    }

    public static int countUsablePickaxes(boolean allowSilkTouch) {
        assert mc.player != null;
        int count = 0;

        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);
            if (VersionHelper.get().isPickaxe(itemStack)) {
                if (kekStance.preventToolBreaking.get()) {
                    if (!allowSilkTouch && !hasEnchantments(itemStack, Enchantments.SILK_TOUCH) && itemStack.getMaxDamage() - itemStack.getDamageValue() > kekStance.minToolDurability.get())
                        count++;
                    if (allowSilkTouch && itemStack.getMaxDamage() - itemStack.getDamageValue() > kekStance.minToolDurability.get()) count++;
                } else {
                    if (!allowSilkTouch && !hasEnchantments(itemStack, Enchantments.SILK_TOUCH))
                        count++;
                    else if (allowSilkTouch) count++;
                }
            }
        }
        return count;
    }

    public static int countBrokenPickaxes() {
        assert mc.player != null;
        int count = 0;

        for (int i = 0; i < mc.player.getInventory().items.size(); i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);
            if (VersionHelper.get().isPickaxe(itemStack) && itemStack.getMaxDamage() - itemStack.getDamageValue() <= kekStance.minToolDurability.get()) {
                count++;
            }
        }
        return count;
    }

    public static int getBrokenPickaxeSlot() {
        assert mc.player != null;
        for (int i = 0; i < mc.player.containerMenu.slots.size(); i++) {
            ItemStack itemStack = mc.player.containerMenu.getSlot(i).getItem();
            if (VersionHelper.get().isPickaxe(itemStack)) {
                if (itemStack.getMaxDamage() - itemStack.getDamageValue() <= kekStance.minToolDurability.get() && i > 26) {
                    return i;
                }
            }
        }
        return -1;
    }

    public static int countEmptySlots() {
        int emptyCount = 0;
        assert mc.player != null;
        for (ItemStack itemStack : mc.player.getInventory().items) {
            if (itemStack.isEmpty()) emptyCount++;
        }
        return emptyCount;
    }

    public static int countEmptyContainerSlots(AbstractContainerMenu handler) {
        int emptyCount = 0;
        int playerInvOffset = SlotUtils.indexToId(SlotUtils.MAIN_START);
        for(int i = 0; i < playerInvOffset; i++) {
            if (handler.getSlot(i).getItem().isEmpty()) emptyCount++;
        }
        return emptyCount;
    }

    public static boolean moveShulkerToHotbar(Item itemInShulker, int hotbarSlot) {
        ItemStack stack = findShulkerWithLeastItems(itemInShulker);

        if (stack == null) {
            debug("No shulker with " + itemInShulker.toString() + " found in the inventory");
            return false;
        }

        int slot = mc.player.getInventory().findSlotMatchingItem(stack);
        if (slot == hotbarSlot) return true;  // already where we want it
        if (slot == -1) return false;         // vanished between the lookup and the move

        InvUtils.move().from(slot).to(hotbarSlot);
        debug("Moving shulker with " + itemInShulker.toString() + " to slot " + hotbarSlot);

        return isShulker(mc.player.getInventory().getItem(hotbarSlot));
    }

    public static boolean moveShulkerWithItemTypeToHotbar(DataComponentType<?> type, int hotbarSlot) {
        ItemStack stack = findShulkerWithLeastItemsOfType(type);

        if (stack == null) {
            debug("No shulker with " + type.toString() + " found in the inventory");
            return false;
        }

        int slot = mc.player.getInventory().findSlotMatchingItem(stack);
        if (slot == hotbarSlot) return true;
        if (slot == -1) return false;

        InvUtils.move().from(slot).to(hotbarSlot);
        debug("Moving shulker with " + type.toString() + " to slot " + hotbarSlot);

        // Confirm rather than assume. Both of these used to end in an unconditional `return true`, so a
        // click the screen handler refused still told the caller a shulker was waiting in the hotbar —
        // which is what latched swappedContainer and wedged the restock.
        return isShulker(mc.player.getInventory().getItem(hotbarSlot));
    }

    public static Item findShulkerItemPos(double radius) {
        if (mc.level == null || mc.player == null) return null;

        AABB area = mc.player.getBoundingBox().inflate(radius);

        for (ItemEntity itemEntity : mc.level.getEntitiesOfClass(ItemEntity.class, area, e-> true)) {
            ItemStack stack = itemEntity.getItem();

            if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock) {
                return itemEntity.getItem().getItem();
            }
        }
        return null;
    }

    public static void restockItemFromShulker(RestockType type, int stacks) {
        if (mc.level == null || mc.player == null || type == null) return;
        HighwayState state = HighwayState.get();
        if (isGatheringItems() || state.isProcessingEchestFarmer()) {
            currentlyRestocking = false;
            return;
        }
        toggleAutoWalk(false);

        // Disable nuker so it doesn't accidentally mine the shulker its restocking from
        Module nuker = Modules.get().get(KekNuker.class);
        if (nuker.isActive()) nuker.toggle();

        if (currentDelay > 0) {
            currentDelay--;
            return;
        }

        // Store screen, sync inventory and fix item stuck on cursor
        if (!hasInitializedRestocking) {
            selectHotbarSlot(8);
            VersionHelper.get().syncInventory();
            hasInitializedRestocking = true;
            debug("Restocking has been initialized, proceeding...");
        }

        if (mc.player.blockPosition().distSqr(restockingStartPosition) > 1.5) {
            PathingHelper.pathTo(restockingStartPosition);
            debug("Player is not at restocking position, calling baritone...");
            return;
        }

        if (!swappedContainer) {
            boolean moved = false;
            switch (type) {
                case PICKAXE_SILK, PICKAXE_NON_SILK -> moved = moveShulkerWithItemTypeToHotbar(TOOL, 8);
                case FOOD -> moved = moveShulkerWithItemTypeToHotbar(FOOD, 8);
                case PAVEMENT -> {
                    Item item = null;
                    if (checkInventoryForItemInShulker(getPavementBlock().asItem()) != null) {
                        item = getPavementBlock().asItem();
                    } else if (getPavementBlock() == Blocks.OBSIDIAN && checkInventoryForItemInShulker(Items.ENDER_CHEST) != null) {
                        item = Items.ENDER_CHEST;
                    }
                    if (item != null) moved = moveShulkerToHotbar(item, 8);
                }
            }
            if (moved) swappedContainer = true;
            currentDelay = delayAfterSwappingItem;
            return;
        }

        if (!placedContainer) {
            restockingCurrentPos = getOffsetPosition(getPlayerInitialDirection());

            if (delayAfterPlacingContainer > 0) {
                setPressed(mc.options.keyShift, false);
                delayAfterPlacingContainer--;
                // Ensure the shulker is placed correctly so it can be opened
                lookAtBlockSideCenter(restockingCurrentPos, Direction.DOWN);
                return;
            }

            if (mc.level.getBlockState(restockingCurrentPos).getBlock() instanceof ShulkerBoxBlock) {
                debug("Shulker box placed successfully!");
                placedContainer = true;
                currentDelay = delayAfterPlacingContainer;
            } else {
                if (!BlockUtils.canPlace(restockingCurrentPos, true) && !mc.level.getBlockState(restockingCurrentPos).canBeReplaced()) {
                    if (kekStance.isActive()) {
                        kekStance.handleBlockClick(restockingCurrentPos, mc.level.getBlockState(restockingCurrentPos), false);
                        debug("Breaking obstructing block at restocking position");
                        return;
                    } else {
                        BlockUtils.breakBlock(restockingCurrentPos, true);
                        debug("Breaking obstructing block at restocking position");
                    }
                } else {
                    // swappedContainer is sticky, but the server can roll the swap back after we set it.
                    // Placing from an empty slot 8 does nothing and we'd sit here retrying it forever, so
                    // re-derive the flag from what is actually in the slot and redo the swap instead.
                    if (!isShulker(mc.player.getInventory().getItem(8))) {
                        debug("Slot 8 is not holding a shulker, redoing the swap");
                        swappedContainer = false;
                        currentDelay = delayAfterSwappingItem;
                        return;
                    }
                    debug("Placing shulkerbox at x: %s y: %s z: %s", restockingCurrentPos.getX(), restockingCurrentPos.getY(), restockingCurrentPos.getZ());
                    selectHotbarSlot(8);
                    PlacementEngine.placeSingleBlock(restockingCurrentPos, Direction.UP, state.getPlacementType(), Manager.silentPlace.get());
                    return;
                }
            }
        }

        if (!(mc.player.containerMenu instanceof ShulkerBoxMenu)) {
            lookAtBlock(restockingCurrentPos);
            mc.gameMode.startPrediction(mc.level, (sequence) ->
                new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(restockingCurrentPos), Direction.UP, restockingCurrentPos, false),
                    sequence));
            debug("Opening shulkerbox at x: %s y: %s z: %s", restockingCurrentPos.getX(), restockingCurrentPos.getY(), restockingCurrentPos.getZ());
            currentDelay = delayBeforeOpeningContainer;
            return;
        }

        if (delayAfterOpeningContainer > 0) {
            delayAfterOpeningContainer--;
            return;
        }

        AbstractContainerMenu handler = mc.player.containerMenu;
        int containerSlots = containerSlotCount(handler);

        if (stacksStolen >= stacks || currentSlotNumber >= containerSlots) {
            debug("Completed item restocking process");
            resetRestockingVariables(true);
            return;
        }

        int stealDelay = INV.delayBetweenStealingSlotsSetting.get();

        if (stealDelay <= 0) {
            // No delay: steal every matching slot in a single tick.
            while (currentSlotNumber < containerSlots && stacksStolen < stacks) {
                if (stealSlot(type, handler, currentSlotNumber)) stacksStolen++;
                currentSlotNumber++;
            }
        } else {
            // Throttled: one slot per tick, waiting `stealDelay` ticks between actual steals.
            if (slotRecentlyMoved) {
                if (stealingDelay < stealDelay) {
                    stealingDelay++;
                    return;
                }
                slotRecentlyMoved = false;
            }
            if (stealSlot(type, handler, currentSlotNumber)) {
                stacksStolen++;
                slotRecentlyMoved = true;
                stealingDelay = 0;
            }
            // Always advance so an empty / non-matching slot can never stall the process.
            currentSlotNumber++;
        }
    }

    /**
     * Number of slots belonging to the open container itself (i.e. everything before the player's
     * inventory). Derived from the handler so it works for any container size, not just 27-slot
     * shulkers/enderchests.
     */
    private static int containerSlotCount(AbstractContainerMenu handler) {
        return Math.max(0, handler.slots.size() - mc.player.getInventory().items.size());
    }

    /**
     * Steals the stack in {@code slot} if it matches {@code type}. Returns true if something was
     * taken. When restocking pickaxes, a broken pickaxe is stashed back into the shulker (if enabled)
     * so it can be repaired later.
     */
    private static boolean stealSlot(RestockType type, AbstractContainerMenu handler, int slot) {
        ItemStack stack = handler.getSlot(slot).getItem();
        if (!shouldSteal(type, stack)) return false;

        String stolen = stack.getItem().getName().getString();
        InvUtils.shiftClick().slotId(slot);

        if ((type == RestockType.PICKAXE_NON_SILK || type == RestockType.PICKAXE_SILK) && getStoreBrokenPickaxes()) {
            int brokenPickaxeSlot = getBrokenPickaxeSlot();
            if (brokenPickaxeSlot != -1) InvUtils.shiftClick().slotId(brokenPickaxeSlot);
        }

        debug("Stealing {%s} from slot [%s]", stolen, slot);
        return true;
    }

    /** Whether {@code stack} is the kind of item the given restock {@code type} should grab. */
    private static boolean shouldSteal(RestockType type, ItemStack stack) {
        if (stack.isEmpty()) return false;
        return switch (type) {
            case PAVEMENT -> stack.getItem() == getPavementBlock().asItem()
                || (getPavementBlock() == Blocks.OBSIDIAN && stack.getItem() == Items.ENDER_CHEST);
            case PICKAXE_NON_SILK -> VersionHelper.get().isPickaxe(stack)
                && !hasEnchantments(stack, Enchantments.SILK_TOUCH)
                && isItemNotBrokenTool(stack);
            case PICKAXE_SILK -> VersionHelper.get().isPickaxe(stack)
                && hasEnchantments(stack, Enchantments.SILK_TOUCH)
                && isItemNotBrokenTool(stack);
            case FOOD -> stack.getComponents().has(FOOD)
                && !Modules.get().get(AutoEat.class).blacklist.get().contains(stack.getItem());
        };
    }

    /**
     * Restocks whole shulkers from the player's enderchest. Mirrors {@link #restockItemFromShulker}
     * but places/opens an enderchest instead of a shulker, and grabs entire shulker boxes that
     * contain the desired {@code type} of item rather than the loose items themselves. Only slots
     * whitelisted in the echest config ({@link EchestSlotConfig}) are checked/taken from.
     */
    public static void restockShulkerFromEchest(RestockType type, int shulkers) {
        if (mc.level == null || mc.player == null || type == null) return;
        HighwayState state = HighwayState.get();
        if (isGatheringItems() || state.isProcessingEchestFarmer()) {
            currentlyRestocking = false;
            return;
        }
        toggleAutoWalk(false);

        // Disable nuker so it doesn't accidentally mine the enderchest it's restocking from
        Module nuker = Modules.get().get(KekNuker.class);
        if (nuker.isActive()) nuker.toggle();

        if (currentDelay > 0) {
            currentDelay--;
            return;
        }

        // Store screen, sync inventory and fix item stuck on cursor
        if (!hasInitializedRestocking) {
            selectHotbarSlot(getSlotWithItem(Items.ENDER_CHEST));
            VersionHelper.get().syncInventory();
            hasInitializedRestocking = true;
            debug("Echest shulker restocking has been initialized, proceeding...");
        }

        if (mc.player.blockPosition().distSqr(restockingStartPosition) > 1.5) {
            PathingHelper.pathTo(restockingStartPosition);
            debug("Player is not at restocking position, calling baritone...");
            return;
        }

        // Move an enderchest to hotbar slot 8 so we can place it and access our ender inventory.
        if (!swappedContainer) {
            int echestSlot = getSlotWithItem(Items.ENDER_CHEST);
            if (echestSlot == -1) {
                debug("No enderchest in inventory to place for echest restock — aborting.");
                resetRestockingVariables(false);
                return;
            } else {
                selectHotbarSlot(echestSlot);
                swappedContainer = true;
                currentDelay = delayAfterSwappingItem;
                return;
            }
        }

        if (!placedContainer) {
            restockingCurrentPos = getOffsetPosition(getPlayerInitialDirection());

            if (delayAfterPlacingContainer > 0) {
                setPressed(mc.options.keyShift, false);
                delayAfterPlacingContainer--;
                // Ensure the enderchest is placed correctly so it can be opened
                lookAtBlockSideCenter(restockingCurrentPos, Direction.DOWN);
                return;
            }

            if (mc.level.getBlockState(restockingCurrentPos).getBlock() instanceof EnderChestBlock) {
                debug("Enderchest placed successfully!");
                placedContainer = true;
                currentDelay = delayAfterPlacingContainer;
            } else {
                if (state.getRecentPlacementAttempts().containsKey(restockingCurrentPos)) return;
                if (!BlockUtils.canPlace(restockingCurrentPos, true) && !mc.level.getBlockState(restockingCurrentPos).canBeReplaced()) {
                    if (kekStance.isActive()) {
                        kekStance.handleBlockClick(restockingCurrentPos, mc.level.getBlockState(restockingCurrentPos), false);
                        debug("Breaking obstructing block at restocking position");
                        return;
                    } else {
                        BlockUtils.breakBlock(restockingCurrentPos, true);
                        debug("Breaking obstructing block at restocking position");
                    }
                } else {
                    debug("Placing enderchest at x: %s y: %s z: %s", restockingCurrentPos.getX(), restockingCurrentPos.getY(), restockingCurrentPos.getZ());
                    switchToItem(Items.ENDER_CHEST, Manager.silentPlace.get());
                    PlacementEngine.placeSingleBlock(restockingCurrentPos, Direction.DOWN, state.getPlacementType(), Manager.silentPlace.get());
                    state.getRecentPlacementAttempts().put(restockingCurrentPos, state.getTickCounter());
                    return;
                }
            }
        }

        if (!(mc.player.containerMenu instanceof ChestMenu)) {
            lookAtBlock(restockingCurrentPos);
            mc.gameMode.startPrediction(mc.level, (sequence) ->
                new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(restockingCurrentPos), Direction.UP, restockingCurrentPos, false),
                    sequence));
            debug("Opening enderchest at x: %s y: %s z: %s", restockingCurrentPos.getX(), restockingCurrentPos.getY(), restockingCurrentPos.getZ());
            currentDelay = delayBeforeOpeningContainer;
            return;
        }

        if (delayAfterOpeningContainer > 0) {
            delayAfterOpeningContainer--;
            return;
        }

        AbstractContainerMenu handler = mc.player.containerMenu;
        int containerSlots = containerSlotCount(handler);

        if (stacksStolen >= shulkers || currentSlotNumber >= containerSlots) {
            debug("Completed echest shulker restocking process");
            resetRestockingVariables(true);
            return;
        }

        int stealDelay = INV.delayBetweenStealingSlotsSetting.get();

        if (stealDelay <= 0) {
            // No delay: grab every matching whitelisted shulker in a single tick.
            while (currentSlotNumber < containerSlots && stacksStolen < shulkers) {
                if (stealShulkerSlot(type, handler, currentSlotNumber)) stacksStolen++;
                currentSlotNumber++;
            }
        } else {
            // Throttled: one slot per tick, waiting `stealDelay` ticks between actual grabs.
            if (slotRecentlyMoved) {
                if (stealingDelay < stealDelay) {
                    stealingDelay++;
                    return;
                }
                slotRecentlyMoved = false;
            }
            if (stealShulkerSlot(type, handler, currentSlotNumber)) {
                stacksStolen++;
                slotRecentlyMoved = true;
                stealingDelay = 0;
            }
            // Always advance so an empty / non-matching / blacklisted slot can never stall the process.
            currentSlotNumber++;
        }
    }

    /** True if {@code stack} is a shulker box item. */
    private static boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    /** True if {@code shulker} is a shulker box that contains at least one item the {@code type} wants. */
    private static boolean shulkerMatches(RestockType type, ItemStack shulker) {
        if (!isShulker(shulker)) return false;
        ItemStack[] contents = new ItemStack[27];
        Utils.getItemsInContainerItem(shulker, contents);
        for (ItemStack stack : contents) {
            if (stack != null && shouldSteal(type, stack)) return true;
        }
        return false;
    }

    /**
     * Grabs the shulker in {@code slot} if the slot is whitelisted in the echest config and the
     * shulker contains an item the {@code type} wants. Returns true if a shulker was taken.
     */
    private static boolean stealShulkerSlot(RestockType type, AbstractContainerMenu handler, int slot) {
        if (!EchestSlotConfig.isWhitelisted(slot)) return false;
        ItemStack stack = handler.getSlot(slot).getItem();
        if (!shulkerMatches(type, stack)) return false;

        String stolen = stack.getItem().getName().getString();
        InvUtils.shiftClick().slotId(slot);
        debug("Grabbing shulker {%s} from echest slot [%s]", stolen, slot);
        return true;
    }

    /**
     * Equips the pickaxe that mines an enderchest fastest, ignoring the {@code preventToolBreaking}
     * durability guard and pulling it out of the main inventory into the hotbar if needed. Used when
     * breaking the placed container during post-restock so a broken/guarded pickaxe can never leave us
     * hand-mining an obsidian-hardness enderchest for minutes. Returns true if a pickaxe was equipped.
     */
    public static boolean switchToFastestPickaxe() {
        if (mc.player == null) return false;
        BlockState echest = Blocks.ENDER_CHEST.defaultBlockState();

        int bestSlot = -1;
        float bestSpeed = -1f;
        for (int i = 0; i < mc.player.getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!VersionHelper.get().isPickaxe(stack)) continue;
            float speed = stack.getDestroySpeed(echest);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }
        if (bestSlot == -1) return false;

        if (bestSlot < 9) {
            InvUtils.swap(bestSlot, false);
        } else {
            int hotbarSlot = moveItemstackToHotbar(mc.player.getInventory().getItem(bestSlot));
            selectHotbarSlot(hotbarSlot);
        }
        return true;
    }

    public static void handlePostRestocking() {
        if (mc.player == null || mc.level == null || restockingCurrentPos == null) return;
        if (currentlyEchestFarming || getIsEchestFarming() || currentlyRestocking) return;
        HighwayState state = HighwayState.get();

        if (mc.screen instanceof AbstractContainerScreen<?> && mc.player.containerMenu != mc.player.inventoryMenu) {
            mc.player.closeContainer();
            mc.player.connection.send(new ServerboundContainerClosePacket(mc.player.inventoryMenu.containerId));
            return;
        }

        // Re-enable nuker
        Module nuker = Modules.get().get(KekNuker.class);
        if (!nuker.isActive()) nuker.toggle();

        if (currentlyPostRestocking) {
            debug("Post-restocking task running...");
            toggleAutoWalk(false);

            Block restockBlock = mc.level.getBlockState(restockingCurrentPos).getBlock();
            if (restockBlock instanceof ShulkerBoxBlock || restockBlock instanceof EnderChestBlock) {
                isBreakingRestockBlock = true;

                // Enderchests have obsidian hardness: if our normal tool is broken or blocked by the
                // durability guard we'd hand-mine it for minutes. Force the fastest pickaxe we have so
                // the break stays quick; fall back to the normal tool selection when we have none.
                if (restockBlock instanceof EnderChestBlock) {
                    if (!switchToFastestPickaxe()) switchToBestTool(restockingCurrentPos);
                } else {
                    switchToBestTool(restockingCurrentPos);
                }

                if (isWithinReach(restockingCurrentPos)) {
                    cancelBaritone();
                    if (kekStance.isActive()) kekStance.handleBlockClick(restockingCurrentPos, mc.level.getBlockState(restockingCurrentPos), false);
                    if (BlockUtils.breakBlock(restockingCurrentPos, true)) {
                        return;
                    }
                } else {
                    if (!PathingHelper.isPathing()) {
                        PathingHelper.pathTo(restockingCurrentPos);
                    }
                }
            }

            if (mc.level.getBlockState(restockingCurrentPos).isAir()) {
                isBreakingRestockBlock = false;
            } else return;

            if (delayAfterRestocking > 0) {
                delayAfterRestocking--;
                return;
            }

            // Find and pick the shulker back up
            Item item = findShulkerItemPos(12);
            if (item != null) gatherItem(item, false);


            if ((mc.level.getBlockState(restockingCurrentPos).getBlock().equals(Blocks.AIR))
                && !isGatheringItems()
                && !state.isItemRestocking()
                && !state.isShulkerRestocking()
                && !isBreakingRestockBlock
                && !state.isProcessingEchestFarmer()) {
                // TODO verifyRestockingSuccess();
                resetRestockingVariables(false);
            }
        }
    }
}
