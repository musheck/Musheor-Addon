// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.item.*;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.WorldUtils.airPlace;

public class Refill extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final Minecraft mc = Minecraft.getInstance();
    public static Refill INSTANCE;

    public Refill() {
        super(musheor.AUTOMATION, "refill", "Places a shulkerbox and refills the inventory with items.");
        INSTANCE = this;
    }

    public final Setting<Item> item = sgGeneral.add(new ItemSetting.Builder()
        .name("item")
        .description("What block to steal / loot from shulker.")
        .defaultValue(Items.OBSIDIAN)
        .build()
    );

    private final Setting<Boolean> fillCompletely = sgGeneral.add(new BoolSetting.Builder()
        .name("fill-all")
        .description("When this setting is enabled, the inventory will be completely filled up until there are no empty slots")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> slotLimit = sgGeneral.add(new IntSetting.Builder()
        .name("max-slots")
        .description("How many slots can maximumly be filled up")
        .defaultValue(10)
        .visible(() -> !fillCompletely.get())
        .build()
    );

    private final Setting<Boolean> placeUpsideDownBelow = sgGeneral.add(new BoolSetting.Builder()
        .name("place-upside-down-below")
        .defaultValue(true)
        .build()
    );

    boolean moved;
    boolean placed;
    boolean opened;
    int slot;
    int taken;
    int delay;
    BlockPos bestPos;
    Direction side;

    @Override
    public void onActivate() {
        moved = false;
        bestPos = null;
        side = Direction.DOWN;
        placed = false;
        opened = false;
        slot = 0;
        taken = 0;
        delay = 5;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if(mc.player == null || mc.level == null) return;
        if (this.isActive()) {
            if (!moved) {
                ItemStack lookingFor = findShulkerWithLeastItems(item.get());

                if (lookingFor != null) {
                    // First check if the player is already holding the desired shulker
                    int slot = mc.player.getInventory().findSlotMatchingItem(lookingFor);
                    if (mc.player.getInventory().selected == slot) {
                        moved = true;
                        return;
                    }


                    // Otherwise, check if the shulker can be found on the hotbar
                    for (int i = 0; i < 9; i++) {
                        if (mc.player.getInventory().getItem(i) == lookingFor) {
                            selectHotbarSlot(i);
                            moved = true;
                            return;
                        }
                    }
                }

                // If the shulker is not on the hotbar, move it to the hotbar (wastes a clickSlot packet)
                int emptySlot = findEmptyHotbarSlot();
                if (moveShulkerToHotbar(item.get(), emptySlot)) {
                    selectHotbarSlot(emptySlot);
                    moved = true;
                    return;
                }
            }

            if (bestPos == null) {
                if (placeUpsideDownBelow.get()) {
                    bestPos = mc.player.blockPosition().atY(mc.player.blockPosition().getY() - 2);
                } else {
                    HitResult hit = mc.hitResult;

                    if (hit instanceof BlockHitResult bhr) {
                        BlockPos adjacent = bhr.getBlockPos();
                        side = bhr.getDirection();
                        bestPos = adjacent.relative(side);
                    }
                }
                return;
            }

            if (!placed) {
                if (BlockUtils.canPlace(bestPos, true)) {
                    placed = airPlace(bestPos, side);
                } else {
                    this.toggle();
                    info("Cannot place shulkerbox at desired position");
                }
                return;
            }

            if (mc.level.getBlockState(bestPos).getBlock() instanceof ShulkerBoxBlock) {
                if (!opened) {
                    if (!(mc.player.containerMenu instanceof ShulkerBoxMenu)) {
                        //lookAtBlock(bestPos);
                        mc.player.connection.send(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(bestPos),
                                Direction.UP,
                                bestPos,
                                false),
                            0)
                        );
                    } else {
                        opened = true;
                    }
                } else {
                    AbstractContainerMenu handler = mc.player.containerMenu;
                    if (delay > 0) {
                        delay--;
                        return;
                    }
                    if (fillCompletely.get()) {
                        for (int i = 0; i < 27; i++) {
                            if (countEmptySlots() > 0) {
                                if (handler.getSlot(slot).getItem().getItem() == item.get()) {
                                    InvUtils.shiftClick().slotId(slot);
                                }
                                slot++;
                            } else {
                                break;
                            }
                        }
                        mc.player.closeContainer();
                        this.toggle();

                    } else {
                        if (taken < slotLimit.get() || slot < 27) {
                            if (handler.getSlot(slot).getItem().getItem() == item.get()) {
                                InvUtils.shiftClick().slotId(slot);
                                taken++;
                            }
                            slot++;
                        } else {
                            mc.player.closeContainer();
                            this.toggle();
                        }
                    }
                }
            }
        }
    }
}
