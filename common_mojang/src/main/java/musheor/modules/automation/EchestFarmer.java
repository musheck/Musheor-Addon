// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PathingHelper;
import musheor.utils.internal.PlacementEngine;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.modules.automation.SourceRemover.isRemovingLavaSources;
import static musheor.modules.features.KekMine.kekStance;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.PlayerUtils.*;
import static musheor.utils.RenderUtils.renderSinglePosition;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.internal.PathingHelper.isPathing;
import static musheor.utils.system.MusheorSystem.Manager;

public class EchestFarmer extends Module {
    private final Setting<Boolean> selfToggle = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("self-toggle")
        .description("Disables when you reach the desired amount of ender chests.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> amount = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("amount")
        .description("The amount of ender chests to farm.")
        .defaultValue(64)
        .sliderRange(1, 64)
        .visible(selfToggle::get)
        .build()
    );

    private final Setting<Boolean> superFarm = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("super-farm-20bps")
        .description("Uses instant rebreak when mining enderchests to speed up the farming process up to 20 blocks per second. Needs a decoy block nearby to hide it from Grim (see KekMine); without one each chest is mined normally.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> rebreakTimeout = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("rebreak-stall-timeout")
        .description("Ticks without progress during instant rebreak before falling back to one normal break.")
        .defaultValue(40)
        .min(5)
        .sliderRange(10, 200)
        .visible(superFarm::get)
        .build()
    );

    /** How long the fallback break is given to land before we go back to rebreaking regardless. */
    private static final int RECOVERY_TICKS = 40;
    /** Ticks between decoy STARTs while rebreaking. */
    private static final int DECOY_INTERVAL = 20;

    public static BlockPos target;
    private int currentCount;
    private boolean initialSetupDone = false;
    private boolean expectingEchest = false;
    private int currentDelay;
    private int placedTimeout;

    // Instant-rebreak stall detection. The STOP_DESTROY_BLOCK shortcut only works while the server still
    // has this position parked from a full break; when it doesn't, the packet is silently ignored.
    private Block lastRebreakBlock;
    private int rebreakStallTicks;
    private int rebreakRecoveryTicks;
    private boolean hiddenFromGrim;
    private int decoyWait;

    public static EchestFarmer instance;

    public EchestFarmer() {
        super(musheor.AUTOMATION, "obi-farmer", "An enderchest farmer that considers the player's inventory space when mining for obsidian, its also really fast");
        instance = this;
    }

    @Override
    public void onDeactivate() {
        target = null;
        cancelBaritone();
        currentDelay = 0;
    }

    @Override
    public void onActivate() {
        target = null;
        currentCount = 0;
        initialSetupDone = false;
        expectingEchest = false;
        placedTimeout = 0;
        lastRebreakBlock = null;
        rebreakStallTicks = 0;
        rebreakRecoveryTicks = 0;
        hiddenFromGrim = false;
        decoyWait = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        HighwayState state = HighwayState.get();
        if (isEating() || isAttacking() || isRemovingLavaSources() || isPathing()) return;

        if (currentDelay > 0) {
            currentDelay--;
            return;
        }

        if (placedTimeout > 0 && expectingEchest) {
            placedTimeout--;
        }

        if (!initialSetupDone) {
            state.setRestockingStartPosition(mc.player.blockPosition());
            if (Modules.get().get(HighwayBuilder.class).isActive()) {
                target = getOffsetPosition(getPlayerInitialDirection());
            } else {
                target = getOffsetPosition(getDirection().getOpposite());
            }
            initialSetupDone = true;
            return;
        }

        boolean isEchestHere = mc.level.getBlockState(target).getBlock() == Blocks.ENDER_CHEST;
        boolean isEmpty = mc.level.getBlockState(target).canBeReplaced();
        boolean isObstructed = !isEchestHere && !isEmpty;
        boolean notAligned = getEuclideanDistance(state.getRestockingStartPosition(), mc.player.blockPosition()) > 1.25;

        if (notAligned) {
            PathingHelper.pathTo(state.getRestockingStartPosition());
            return;
        }

        if ((selfToggle.get() && currentCount >= amount.get()) || countUsablePickaxes(false) == 0) {
            MusheorSystem.debug("Mining last enderchest...");
            if (isEchestHere || isObstructed) {
                switchToPickaxe(false);
                if (kekStance.isActive()) kekStance.handleBlockClick(target, mc.level.getBlockState(target), false);
                else BlockUtils.breakBlock(target, true);
                return;
            }
            state.setProcessingEchestFarmer(false);
            toggle();
            return;
        }

        FindItemResult echest = InvUtils.findInHotbar(Items.ENDER_CHEST);
        if (!echest.found()) {
            if (countNormalItems(Items.ENDER_CHEST) < 8) {
                state.setProcessingEchestFarmer(false);
                toggle();
                return;
            }
            moveItemToHotbar(Items.ENDER_CHEST);
            return;
        }

        if (mc.gui.screen() instanceof ContainerScreen) {
            mc.gui.screen().onClose();
        }

        if (isObstructed && currentCount < 2) {
            if (kekStance.isActive()) kekStance.handleBlockClick(target, mc.level.getBlockState(target), false);
            else BlockUtils.breakBlock(target, true);
            return;
        }

        boolean rebreaking = superFarm.get() && currentCount >= 2;
        if (rebreaking && rebreakRecoveryTicks == 0) {
            switchToPickaxe(false);
            if (decoyWait > 0) decoyWait--;
            if (decoyWait == 0 && kekStance.sendDecoyStart()) {
                hiddenFromGrim = true;
                decoyWait = DECOY_INTERVAL;
            }
            if (!hiddenFromGrim) rebreaking = false;
        }

        if (superFarm.get() && (currentCount < 2 || rebreaking)) {
            if (currentCount < 2) {
                if (isEmpty && (!expectingEchest || placedTimeout == 0)) {
                    if (!prepareForPlacement(Items.ENDER_CHEST)) {
                        currentDelay = Manager.swapDelay.get();
                        return;
                    }
                    placeEchest();
                    expectingEchest = true;
                    placedTimeout = 10;
                } else if (isEchestHere) {
                    if (kekStance.isActive()) kekStance.handleBlockClick(target, mc.level.getBlockState(target), false);
                    else {
                        switchToPickaxe(false);
                        BlockUtils.breakBlock(target, true);
                    }
                    expectingEchest = false;
                    placedTimeout = 0;
                }
            } else {
                // Progress is the block at the target changing state at all — it flips between chest and
                // air constantly while rebreaking works, so a frozen state means the shortcut is dead.
                Block here = mc.level.getBlockState(target).getBlock();
                if (here != lastRebreakBlock) {
                    lastRebreakBlock = here;
                    rebreakStallTicks = 0;
                } else if (!isEmpty && rebreakRecoveryTicks == 0) {
                    // Only a block sitting there unbroken counts as a stall. An empty target is the
                    // placement path's problem, which placedTimeout already handles.
                    rebreakStallTicks++;
                }

                if (rebreakRecoveryTicks > 0) {
                    if (isEmpty) {
                        rebreakRecoveryTicks = 0;
                        return;
                    } else {
                        rebreakRecoveryTicks--;
                        hiddenFromGrim = false; // a real START on the chest
                        decoyWait = 0;
                        switchToPickaxe(false);
                        if (kekStance.isActive()) kekStance.handleBlockClick(target, mc.level.getBlockState(target), false);
                        else BlockUtils.breakBlock(target, true);
                        return;
                    }
                } else if (rebreakStallTicks >= rebreakTimeout.get()) {
                    // Hand the next few ticks to a normal break, then resume rebreaking from there.
                    MusheorSystem.debug("Rebreak stalled for %s ticks, falling back to a normal break", rebreakStallTicks);
                    rebreakStallTicks = 0;
                    rebreakRecoveryTicks = RECOVERY_TICKS;
                    return;
                }

                if (isEmpty && (placedTimeout == 0)) {
                    placeEchest();
                }
                switchToPickaxe(false);
                kekStance.sendSequencedAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, target);
            }
        } else {
            if (isEchestHere) {
                hiddenFromGrim = false;
                switchToPickaxe(false);
                if (kekStance.isActive()) kekStance.handleBlockClick(target, mc.level.getBlockState(target), false);
                else BlockUtils.breakBlock(target, true);
                expectingEchest = false;
                placedTimeout = 0;
                return;
            }
            if (isEmpty && (!expectingEchest || placedTimeout == 0)) {
                if (!prepareForPlacement(Items.ENDER_CHEST)) {
                    currentDelay = Manager.swapDelay.get();
                    return;
                }
                placeEchest();
                expectingEchest = true;
                placedTimeout = 10;
            }
        }
    }

    private void placeEchest() {
        switchToItem(Items.ENDER_CHEST, Manager.silentPlace.get());
        if (HighwayState.get().getPlacementType().equals(MusheorSystem.PlacementType.Rotate)) lookAtBlockSideCenter(target, Direction.DOWN);
        PlacementEngine.placeSingleBlock(target, Direction.DOWN, HighwayState.get().getPlacementType(), Manager.silentPlace.get());
        currentCount++;
    }
}
