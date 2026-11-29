// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 *
 * edited by musheck
 */

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.List;
import java.util.function.Predicate;


public class HotbarReplenish extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    private final Setting<Integer> threshold = sgGeneral.add(new IntSetting.Builder()
        .name("threshold").description("The threshold of items left to trigger replenishment.")
        .defaultValue(16).sliderRange(1, 63).build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay").description("Delay between slot movements in ticks").defaultValue(2).build()
    );

    private final Setting<List<Item>> offhandSlot = sgGeneral.add(new ItemListSetting.Builder()
        .name("offhand-item").description("Item to maintain offhand slot..").defaultValue().build()
    );

    private final Setting<List<Item>> slot1Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-1").description("Item to maintain in the first hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot2Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-2").description("Item to maintain in the second hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot3Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-3").description("Item to maintain in the third hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot4Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-4").description("Item to maintain in the fourth hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot5Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-5").description("Item to maintain in the fifth hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot6Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-6").description("Item to maintain in the sixth hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot7Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-7").description("Item to maintain in the seventh hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot8Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-8").description("Item to maintain in the eighth hotbar slot.").defaultValue().build()
    );

    private final Setting<List<Item>> slot9Item = sgGeneral.add(new ItemListSetting.Builder()
        .name("slot-9").description("Item to maintain in the ninth hotbar slot.").defaultValue().build()
    );


    private static final int OFFHAND = SlotUtils.OFFHAND;
    private static final int[] MANAGED_SLOTS = {0, 1, 2, 3, 4, 5, 6, 7, 8, OFFHAND};
    private int delayTicks;

    public HotbarReplenish() {
        super(musheor.AUTOMATION, "hotbar-replenish", "Automatically refills specific items in each hotbar slot. Each slot independently configurable.");
    }

    @Override
    public void onActivate() {
        delayTicks = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!isActive()) return;
        if (mc.player == null || mc.world == null) return;

        if (Modules.get().get(HighwayBuilder.class).isActive() && !slot9Item.get().isEmpty()) {
            slot9Item.reset();
            ChatUtils.warning("Warning: Reset last slot in Hotbar-Replenish because HighwayBuilder restocking reserves this for restocking!");
        }

        if (delayTicks > 0) {
            delayTicks--;
            return;
        }

        for (int slot : MANAGED_SLOTS) {
            if (replenishSlot(slot)) {
                delayTicks = delay.get();
                return;
            }
        }
    }

    private boolean replenishSlot(int slot) {
        List<Item> allowed = allowedFor(slot);
        if (allowed.isEmpty()) return false;

        ItemStack current = stackIn(slot);
        if (!current.isEmpty() && allowed.contains(current.getItem())) {
            // Correct item already here — only act when it is running low. Unstackable items (tools, shulkers) can never be topped up, so they are always considered satisfied.
            if (!current.isStackable() || current.getCount() > threshold.get()) return false;

            // Merge only from an identical stack; components differ between e.g. named items
            int source = findSource(stack -> ItemStack.areItemsAndComponentsEqual(stack, current), slot);
            if (source == -1) return false;

            InvUtils.move().from(source).to(slot);
            return true;
        }

        // Empty, or holding something it shouldn't. Force the desired item in — move() swaps, so the wrong item ends up where the replacement came from rather than being dropped.
        int source = findSource(stack -> allowed.contains(stack.getItem()), slot);
        if (source == -1) return false;

        InvUtils.move().from(source).to(slot);
        return true;
    }

    private int findSource(Predicate<ItemStack> wanted, int excludedSlot) {
        assert mc.player != null;

        int best = -1;
        int bestCount = Integer.MAX_VALUE;

        for (int i = 0; i <= SlotUtils.MAIN_END; i++) {
            if (i == excludedSlot) continue;
            if (!allowedFor(i).isEmpty()) continue;

            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty() || !wanted.test(stack)) continue;

            if (stack.getCount() < bestCount) {
                best = i;
                bestCount = stack.getCount();
            }
        }

        return best;
    }

    // The offhand lives at a different index in PlayerInventory than it does in Meteor's slot space
    private ItemStack stackIn(int slot) {
        assert mc.player != null;
        return slot == OFFHAND ? mc.player.getOffHandStack() : mc.player.getInventory().getStack(slot);
    }

    // Items permitted in @args slot; empty means the slot is unmanaged
    private List<Item> allowedFor(int slot) {

        if (slot == OFFHAND) return offhandSlot.get();
        return switch (slot) {
            case 0 -> slot1Item.get();
            case 1 -> slot2Item.get();
            case 2 -> slot3Item.get();
            case 3 -> slot4Item.get();
            case 4 -> slot5Item.get();
            case 5 -> slot6Item.get();
            case 6 -> slot7Item.get();
            case 7 -> slot8Item.get();
            case 8 -> slot9Item.get();
            default -> List.of();
        };
    }
}
