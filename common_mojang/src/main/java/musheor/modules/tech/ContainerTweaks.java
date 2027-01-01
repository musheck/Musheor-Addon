// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import net.minecraft.world.item.ItemStackTemplate;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import musheor.musheor;
import musheor.utils.internal.RateController;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import java.util.ArrayList;
import java.util.List;

import static musheor.utils.manager.InventoryManager.countEmptyContainerSlots;
import static musheor.utils.manager.InventoryManager.countEmptySlots;

public class ContainerTweaks extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final Minecraft mc = Minecraft.getInstance();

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

    private void moveSlots(AbstractContainerMenu handler, int start, int end, boolean steal) {
        for (int i = start; i < end; i++) {
            if (preventPacketKick()) break;
            if (countEmptySlots() == 0 && steal) break;
            if (countEmptyContainerSlots(handler) == 0 && !steal) break;
            if (!handler.getSlot(i).hasItem()) continue;

            ItemStack stack = handler.getSlot(i).getItem();

            if(!isShulker(stack) && onlyShulkers.get()) continue;

            if (mc.gui.screen() == null || !Utils.canUpdate()) break;

            mc.gameMode.handleContainerInput(handler.containerId, i, 0, ContainerInput.QUICK_MOVE, mc.player);
        }
    }

    public void moveMatching(AbstractContainerMenu handler, Slot clickedSlot) {
        ItemStack target = clickedSlot.getItem().copy();
        if (target.isEmpty()) return;

        boolean clickedInPlayerInv =
            clickedSlot.container == mc.player.getInventory();

        MeteorExecutor.execute(() -> {
            for (int i = 0; i < handler.slots.size(); i++) {

                if (countEmptySlots() == 0 && !clickedInPlayerInv) break;
                if (countEmptyContainerSlots(handler) == 0 && clickedInPlayerInv) break;
                if (preventPacketKick()) break;

                Slot slot = handler.getSlot(i);

                if (clickedInPlayerInv) {
                    if (slot.container != mc.player.getInventory()) continue;
                } else {
                    if (slot.container == mc.player.getInventory()) continue;
                }

                if (!slot.hasItem()) continue;
                if(!isShulker(slot.getItem()) && onlyShulkers.get()) continue;

                if (!ItemStack.isSameItemSameComponents(slot.getItem(), target)) continue;

                if (mc.gui.screen() == null || !Utils.canUpdate()) break;

                mc.gameMode.handleContainerInput(handler.containerId, i, 0, ContainerInput.QUICK_MOVE, mc.player);
            }
        });
    }

    public void moveAll(AbstractContainerMenu handler, Slot clickedSlot) {
        ItemStack target = clickedSlot.getItem();
        if (target.isEmpty()) return;

        boolean clickedInPlayerInv =
            clickedSlot.container == mc.player.getInventory();

        MeteorExecutor.execute(() -> {
            for (int i = 0; i < handler.slots.size(); i++) {

                if (countEmptySlots() == 0 && !clickedInPlayerInv) break;
                if (countEmptyContainerSlots(handler) == 0 && clickedInPlayerInv) break;
                if (preventPacketKick()) break;

                Slot slot = handler.getSlot(i);

                if (clickedInPlayerInv) {
                    if (slot.container != mc.player.getInventory()) continue;
                } else {
                    if (slot.container == mc.player.getInventory()) continue;
                }

                if (!slot.hasItem()) continue;
                if(!isShulker(slot.getItem()) && onlyShulkers.get()) continue;

                if (mc.gui.screen() == null || !Utils.canUpdate()) break;

                mc.gameMode.handleContainerInput(handler.containerId, i, 0, ContainerInput.QUICK_MOVE, mc.player);
            }
        });
    }

    public void steal(AbstractContainerMenu handler) {
        MeteorExecutor.execute(() -> moveSlots(handler, 0, SlotUtils.indexToId(SlotUtils.MAIN_START), true));
    }

    public void dump(AbstractContainerMenu handler) {
        int playerInvOffset = SlotUtils.indexToId(SlotUtils.MAIN_START);
        MeteorExecutor.execute(() -> moveSlots(handler, playerInvOffset, playerInvOffset + 4 * 9, false));
    }

    public void bundleItems(AbstractContainerMenu handler) {
        if (bundleItemList.get().isEmpty()) return;
        MeteorExecutor.execute(() -> {
            int playerInvStart = SlotUtils.indexToId(SlotUtils.MAIN_START);

            // Scan all slots for empty bundles; source items from the opposite side
            for (int i = 0; i < handler.slots.size(); i++) {
                Slot bundleSlotRef = handler.getSlot(i);
                if (!bundleSlotRef.hasItem()) continue;
                if (!(bundleSlotRef.getItem().getItem() instanceof BundleItem)) continue;
                if (!isBundleEmpty(bundleSlotRef.getItem())) continue;

                boolean bundleInPlayerInv = i >= playerInvStart;
                int srcStart = bundleInPlayerInv ? 0 : playerInvStart;
                int srcEnd   = bundleInPlayerInv ? playerInvStart : handler.slots.size();

                for (Item targetItem : bundleItemList.get()) {
                    if (mc.gui.screen() == null || !Utils.canUpdate()) return;
                    if (preventPacketKick()) return;

                    int srcSlot = -1;
                    for (int j = srcStart; j < srcEnd; j++) {
                        Slot s = handler.getSlot(j);
                        if (s.hasItem() && s.getItem().getItem() == targetItem) {
                            srcSlot = j;
                            break;
                        }
                    }
                    if (srcSlot == -1) continue;

                    mc.gameMode.handleContainerInput(handler.containerId, srcSlot, 0, ContainerInput.PICKUP, mc.player);
                    mc.gameMode.handleContainerInput(handler.containerId, i, 0, ContainerInput.PICKUP, mc.player);
                }
            }
        });
    }

    public void unbundleItems(AbstractContainerMenu handler) {
        if (bundleItemList.get().isEmpty()) return;
        MeteorExecutor.execute(() -> {
            int playerInvStart = SlotUtils.indexToId(SlotUtils.MAIN_START);

            // Scan all slots for bundles; deposit extracted items on the opposite side
            for (int i = 0; i < handler.slots.size(); i++) {
                Slot slot = handler.getSlot(i);
                if (!slot.hasItem()) continue;
                if (!(slot.getItem().getItem() instanceof BundleItem)) continue;

                BundleContents contents = slot.getItem().getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
                if (contents.isEmpty()) continue;

                int extractCount = 0;
                for (ItemStack bundled : contents.items().stream().map(ItemStackTemplate::create).toList()) {
                    if (bundleItemList.get().contains(bundled.getItem())) extractCount++;
                }
                if (extractCount == 0) continue;

                boolean bundleInPlayerInv = i >= playerInvStart;
                int dstStart = bundleInPlayerInv ? 0 : playerInvStart;
                int dstEnd   = bundleInPlayerInv ? playerInvStart : handler.slots.size();

                for (int k = 0; k < extractCount; k++) {
                    if (mc.gui.screen() == null || !Utils.canUpdate()) return;
                    if (preventPacketKick()) return;
                    if (bundleInPlayerInv && countEmptyContainerSlots(handler) == 0) return;
                    if (!bundleInPlayerInv && countEmptySlots() == 0) return;

                    mc.gameMode.handleContainerInput(handler.containerId, i, 1, ContainerInput.PICKUP, mc.player);

                    for (int j = dstStart; j < dstEnd; j++) {
                        if (!handler.getSlot(j).hasItem()) {
                            mc.gameMode.handleContainerInput(handler.containerId, j, 0, ContainerInput.PICKUP, mc.player);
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
        return stack.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY).isEmpty();
    }

    boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem && ((BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock;
    }
}

