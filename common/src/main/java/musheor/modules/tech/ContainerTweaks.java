// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import musheor.musheor;
import musheor.utils.internal.RateController;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BundleContentsComponent;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BundleItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

import java.util.ArrayList;
import java.util.List;

import static musheor.utils.manager.InventoryManager.countEmptyContainerSlots;
import static musheor.utils.manager.InventoryManager.countEmptySlots;

public class ContainerTweaks extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final MinecraftClient mc = MinecraftClient.getInstance();

    public static ContainerTweaks CTInstance;

    private final Setting<Boolean> onlyShulkers = sgGeneral.add(new BoolSetting.Builder()
        .name("only-shulkers")
        .description("Only moves shulkers.")
        .defaultValue(true)
        .build()
    );

    public final Setting<Boolean> showButtons = sgGeneral.add(new BoolSetting.Builder()
        .name("show-buttons")
        .description("Shows stealing and dumping buttons.")
        .defaultValue(false)
        .build()
    );

    public final Setting<Keybind> moveMatchingKeybind = sgGeneral.add(new KeybindSetting.Builder()
        .name("move-matching")
        .description("Moves all matching items between inventories.")
        .defaultValue(Keybind.none())
        .build()
    );

    public final Setting<Keybind> moveAllKeybind = sgGeneral.add(new KeybindSetting.Builder()
        .name("move-all")
        .description("Moves all items from one inventory to the other.")
        .defaultValue(Keybind.none())
        .build()
    );

    public final Setting<List<Item>> bundleItemList = sgGeneral.add(new ItemListSetting.Builder()
        .name("bundle-item-whitelist")
        .description("Items that are allowed to be bundled / unbundled")
        .defaultValue(new ArrayList<>())
        .build()
    );

    public final Setting<Integer> stealOffsetX = sgGeneral.add(new IntSetting.Builder()
        .name("steal-offset-x").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> stealOffsetY = sgGeneral.add(new IntSetting.Builder()
        .name("steal-offset-y").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> dumpOffsetX = sgGeneral.add(new IntSetting.Builder()
        .name("dump-offset-x").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> dumpOffsetY = sgGeneral.add(new IntSetting.Builder()
        .name("dump-offset-y").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> bundleOffsetX = sgGeneral.add(new IntSetting.Builder()
        .name("bundle-offset-x").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> bundleOffsetY = sgGeneral.add(new IntSetting.Builder()
        .name("bundle-offset-y").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> unbundleOffsetX = sgGeneral.add(new IntSetting.Builder()
        .name("unbundle-offset-x").defaultValue(0).visible(() -> false).build());
    public final Setting<Integer> unbundleOffsetY = sgGeneral.add(new IntSetting.Builder()
        .name("unbundle-offset-y").defaultValue(0).visible(() -> false).build());

    public ContainerTweaks() {
        super(musheor.MAIN, "container-tweaks", "A more advanced way to steal and store items in containers");
        CTInstance = this;
    }

    private void moveSlots(ScreenHandler handler, int start, int end, boolean steal) {
        for (int i = start; i < end; i++) {
            if (preventPacketKick()) break;
            if (countEmptySlots() == 0 && steal) break;
            if (countEmptyContainerSlots(handler) == 0 && !steal) break;
            if (!handler.getSlot(i).hasStack()) continue;

            ItemStack stack = handler.getSlot(i).getStack();

            if(!isShulker(stack) && onlyShulkers.get()) continue;

            if (mc.currentScreen == null || !Utils.canUpdate()) break;

            mc.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
        }
    }

    public void moveMatching(ScreenHandler handler, Slot clickedSlot) {
        ItemStack target = clickedSlot.getStack().copy();
        if (target.isEmpty()) return;

        boolean clickedInPlayerInv =
            clickedSlot.inventory == mc.player.getInventory();

        MeteorExecutor.execute(() -> {
            for (int i = 0; i < handler.slots.size(); i++) {

                if (countEmptySlots() == 0 && !clickedInPlayerInv) break;
                if (countEmptyContainerSlots(handler) == 0 && clickedInPlayerInv) break;
                if (preventPacketKick()) break;

                Slot slot = handler.getSlot(i);

                if (clickedInPlayerInv) {
                    if (slot.inventory != mc.player.getInventory()) continue;
                } else {
                    if (slot.inventory == mc.player.getInventory()) continue;
                }

                if (!slot.hasStack()) continue;
                if(!isShulker(slot.getStack()) && onlyShulkers.get()) continue;

                if (!ItemStack.areItemsAndComponentsEqual(slot.getStack(), target)) continue;

                if (mc.currentScreen == null || !Utils.canUpdate()) break;

                mc.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
            }
        });
    }

    public void moveAll(ScreenHandler handler, Slot clickedSlot) {
        ItemStack target = clickedSlot.getStack();
        if (target.isEmpty()) return;

        boolean clickedInPlayerInv =
            clickedSlot.inventory == mc.player.getInventory();

        MeteorExecutor.execute(() -> {
            for (int i = 0; i < handler.slots.size(); i++) {

                if (countEmptySlots() == 0 && !clickedInPlayerInv) break;
                if (countEmptyContainerSlots(handler) == 0 && clickedInPlayerInv) break;
                if (preventPacketKick()) break;

                Slot slot = handler.getSlot(i);

                if (clickedInPlayerInv) {
                    if (slot.inventory != mc.player.getInventory()) continue;
                } else {
                    if (slot.inventory == mc.player.getInventory()) continue;
                }

                if (!slot.hasStack()) continue;
                if(!isShulker(slot.getStack()) && onlyShulkers.get()) continue;

                if (mc.currentScreen == null || !Utils.canUpdate()) break;

                mc.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
            }
        });
    }

    public void steal(ScreenHandler handler) {
        MeteorExecutor.execute(() -> moveSlots(handler, 0, SlotUtils.indexToId(SlotUtils.MAIN_START), true));
    }

    public void dump(ScreenHandler handler) {
        int playerInvOffset = SlotUtils.indexToId(SlotUtils.MAIN_START);
        MeteorExecutor.execute(() -> moveSlots(handler, playerInvOffset, playerInvOffset + 4 * 9, false));
    }

    public void bundleItems(ScreenHandler handler) {
        if (bundleItemList.get().isEmpty()) return;
        MeteorExecutor.execute(() -> {
            int playerInvStart = SlotUtils.indexToId(SlotUtils.MAIN_START);

            // Scan all slots for empty bundles; source items from the opposite side
            for (int i = 0; i < handler.slots.size(); i++) {
                Slot bundleSlotRef = handler.getSlot(i);
                if (!bundleSlotRef.hasStack()) continue;
                if (!(bundleSlotRef.getStack().getItem() instanceof BundleItem)) continue;
                if (!isBundleEmpty(bundleSlotRef.getStack())) continue;

                boolean bundleInPlayerInv = i >= playerInvStart;
                int srcStart = bundleInPlayerInv ? 0 : playerInvStart;
                int srcEnd   = bundleInPlayerInv ? playerInvStart : handler.slots.size();

                for (Item targetItem : bundleItemList.get()) {
                    if (mc.currentScreen == null || !Utils.canUpdate()) return;
                    if (preventPacketKick()) return;

                    int srcSlot = -1;
                    for (int j = srcStart; j < srcEnd; j++) {
                        Slot s = handler.getSlot(j);
                        if (s.hasStack() && s.getStack().getItem() == targetItem) {
                            srcSlot = j;
                            break;
                        }
                    }
                    if (srcSlot == -1) continue;

                    mc.interactionManager.clickSlot(handler.syncId, srcSlot, 0, SlotActionType.PICKUP, mc.player);
                    mc.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.PICKUP, mc.player);
                }
            }
        });
    }

    public void unbundleItems(ScreenHandler handler) {
        if (bundleItemList.get().isEmpty()) return;
        MeteorExecutor.execute(() -> {
            int playerInvStart = SlotUtils.indexToId(SlotUtils.MAIN_START);

            // Scan all slots for bundles; deposit extracted items on the opposite side
            for (int i = 0; i < handler.slots.size(); i++) {
                Slot slot = handler.getSlot(i);
                if (!slot.hasStack()) continue;
                if (!(slot.getStack().getItem() instanceof BundleItem)) continue;

                BundleContentsComponent contents = slot.getStack().getOrDefault(DataComponentTypes.BUNDLE_CONTENTS, BundleContentsComponent.DEFAULT);
                if (contents.isEmpty()) continue;

                int extractCount = 0;
                for (ItemStack bundled : contents.iterate()) {
                    if (bundleItemList.get().contains(bundled.getItem())) extractCount++;
                }
                if (extractCount == 0) continue;

                boolean bundleInPlayerInv = i >= playerInvStart;
                int dstStart = bundleInPlayerInv ? 0 : playerInvStart;
                int dstEnd   = bundleInPlayerInv ? playerInvStart : handler.slots.size();

                for (int k = 0; k < extractCount; k++) {
                    if (mc.currentScreen == null || !Utils.canUpdate()) return;
                    if (preventPacketKick()) return;
                    if (bundleInPlayerInv && countEmptyContainerSlots(handler) == 0) return;
                    if (!bundleInPlayerInv && countEmptySlots() == 0) return;

                    mc.interactionManager.clickSlot(handler.syncId, i, 1, SlotActionType.PICKUP, mc.player);

                    for (int j = dstStart; j < dstEnd; j++) {
                        if (!handler.getSlot(j).hasStack()) {
                            mc.interactionManager.clickSlot(handler.syncId, j, 0, SlotActionType.PICKUP, mc.player);
                            break;
                        }
                    }
                }
            }
        });
    }

    private boolean preventPacketKick() {
        if(!RateController.canClickSlot()) {
            warning("§cCancelled slot movement to prevent packet kick!");
            return true;
        }
        return false;
    }

    private boolean isBundleEmpty(ItemStack stack) {
        return stack.getOrDefault(DataComponentTypes.BUNDLE_CONTENTS, BundleContentsComponent.DEFAULT).isEmpty();
    }

    boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem && ((BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock;
    }
}

