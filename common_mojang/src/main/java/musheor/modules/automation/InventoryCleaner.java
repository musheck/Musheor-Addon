// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static musheor.utils.manager.InventoryManager.checkIfEmptyShulker;
import static musheor.utils.PlayerUtils.toggleAutoWalk;
import static musheor.utils.WorldUtils.Direction8.getOppositeYaw;

public class InventoryCleaner extends Module {

    private static final Minecraft mc = Minecraft.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> dropEmptyShulkers = sgGeneral.add(new BoolSetting.Builder()
        .name("drop-empty-shulker")
        .description("Allow the paver to dispose of empty shulkerboxes.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> shulkerGraceTicks = sgGeneral.add(new IntSetting.Builder()
        .name("shulker-grace-ticks")
        .description("Ticks a shulker must appear empty before it is dropped. Prevents dropping freshly picked-up shulkers whose contents haven't synced from the server yet.")
        .defaultValue(5)
        .sliderRange(2, 20)
        .visible(this.dropEmptyShulkers::get)
        .build()
    );

    private final Setting<Boolean> ignoreHotbar = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-hotbar")
        .description("Ignore items in the player's hotbar.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> rotateDrop = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate-drop")
        .description("Drop items behind you")
        .defaultValue(false)
        .build()
    );

    private final Setting<ItemFilterList> itemFilter = sgGeneral.add(new EnumSetting.Builder<ItemFilterList>()
        .name("item-filter")
        .description("Whitelist keeps selected items in the inventory, Blacklist throws selected items out.")
        .defaultValue(ItemFilterList.Blacklist)
        .build()
    );

    private final Setting<List<Item>> dropItemList = sgGeneral.add(new ItemListSetting.Builder()
        .name("drop-item-list")
        .description("List of items.")
        .defaultValue(Items.NETHERRACK)
        .build()
    );

    private final Setting<Integer> dropDelay = sgGeneral.add(new IntSetting.Builder()
        .name("drop-delay")
        .description("Delay between dropping items.")
        .defaultValue(2)
        .sliderRange(1, 20)
        .build()
    );


    public InventoryCleaner() {
        super(musheor.AUTOMATION, "inv-cleaner",
            "Automatically dispose of unwanted items.");
    }

    private int disposalDelay = 0;
    private final Map<Integer, Integer> emptyShulkerTicks = new HashMap<>();

    @Override
    public WWidget getWidget(GuiTheme theme)
    {
        WVerticalList list = theme.verticalList();
        WButton scanInventoryAndSetItems = list.add(theme.button("Blacklist inventory")).widget();
        scanInventoryAndSetItems.action = this::setInventoryList;
        return list;
    }

    @Override
    public void onDeactivate() {
        disposalDelay = 0;
        emptyShulkerTicks.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        int firstSlot = !ignoreHotbar.get() ? 0 : 9;

        // Always update the grace-period counters every tick so the timer runs
        // even while disposalDelay is counting down between drops.
        for (int i = firstSlot; i < mc.player.getInventory().items.size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock
                    && checkIfEmptyShulker(stack)) {
                emptyShulkerTicks.merge(i, 1, Integer::sum);
            } else {
                emptyShulkerTicks.remove(i);
            }
        }

        // Find item in the player's inventory, excluding the hotbar
        for (int i = firstSlot; i < mc.player.getInventory().items.size(); i++) {
            if (disposalDelay < dropDelay.get()) {
                disposalDelay++;
                return;
            }
            ItemStack itemStack = mc.player.getInventory().getItem(i);

            // Only drop empty shulkers that have been confirmed empty for enough ticks
            // to rule out server-side content sync lag on pickup.
            if ((itemStack.getItem() instanceof BlockItem && ((BlockItem) itemStack.getItem()).getBlock() instanceof ShulkerBoxBlock)) {
                if (dropEmptyShulkers.get() && checkIfEmptyShulker(itemStack)
                        && emptyShulkerTicks.getOrDefault(i, 0) >= shulkerGraceTicks.get()) {
                    emptyShulkerTicks.remove(i);
                    if (rotateDrop.get()) {
                        rotateAndDrop(i);
                    } else {
                        InvUtils.drop().slot(i);
                    }
                    disposalDelay = 0;
                }
                continue;
            }

            if (itemStack.getItem() == Items.AIR) continue;
            if (itemFilter.get() == ItemFilterList.Blacklist && dropItemList.get().contains(itemStack.getItem()))
                continue;
            if (itemFilter.get() == ItemFilterList.Whitelist && !dropItemList.get().contains(itemStack.getItem()))
                continue;

            if(rotateDrop.get()) {
                rotateAndDrop(i);
                disposalDelay = 0;
            } else {
                InvUtils.drop().slot(i);
                disposalDelay = 0;
            }
        }
    }

    private void setInventoryList() {
        if (mc.player == null || mc.level == null) return;
        dropItemList.get().clear();
        itemFilter.set(ItemFilterList.Blacklist);

        for (int i = 0; i <= mc.player.getInventory().getContainerSize(); i++) {
            Item currentItem = mc.player.getInventory().getItem(i).getItem();

            if(dropItemList.get().contains(currentItem)) continue;
            dropItemList.get().add(currentItem);
        }
        ChatUtils.info("Inventory scanned and blacklisted!");
    }

    private void rotateAndDrop(int i) {
        assert mc.player != null;
        float previousYaw = mc.player.getYRot();
        toggleAutoWalk(false);
        mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(getOppositeYaw(mc.player.getYRot()), -20, mc.player.onGround(), false));
        InvUtils.drop().slot(i);
        mc.player.setYRot(previousYaw);
    }

    public enum ItemFilterList {
        Blacklist,
        Whitelist
    }
}
