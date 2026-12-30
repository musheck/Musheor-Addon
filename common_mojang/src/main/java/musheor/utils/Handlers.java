// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils;

import musheor.utils.WorldUtils.Direction8;
import musheor.utils.internal.HighwayDetector;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PathingHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import musheor.modules.automation.EchestFarmer;
import musheor.modules.automation.HighwayBuilder.HighwayType;
import musheor.modules.automation.HighwayBuilder.Mode;
import musheor.modules.automation.HighwayBuilder.ScaffoldMode;
import musheor.modules.automation.KekBounce;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static meteordevelopment.meteorclient.utils.player.ChatUtils.error;
import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.modules.automation.EchestFarmer.target;
import static musheor.modules.automation.KekNuker.*;
import static musheor.modules.automation.SourceRemover.isRemovingLavaSources;
import static musheor.utils.BlockPositions.*;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.PlayerUtils.*;
import static musheor.utils.StatsHandler.distanceTravelled;
import static musheor.utils.StatsHandler.getDistanceTravelled;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.WorldUtils.Direction8.*;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.system.MusheorSystem.debug;

public class Handlers {
    public static final Minecraft mc = Minecraft.getInstance();

    public static void handleEchestFarming() {
        HighwayState state = HighwayState.get();
        setModuleSetting(EchestFarmer.class, "self-toggle", true);
        state.setRestockingStartPosition(mc.player.blockPosition());

        if (!isOnHighway()) {
            toggleAutoWalk(false);
            if (!PathingHelper.isPathing()) {
                pathToHighway();
            }
            return;
        }

        if (!state.isProcessingEchestFarmer()) {
            assert mc.player != null;

            int remaining = countNormalItems(Items.ENDER_CHEST) - 8;
            if (remaining > 0) setModuleSetting(EchestFarmer.class, "amount", Math.min(remaining, countEmptySlots() * 8));

            toggleAutoWalk(false);

            state.setProcessingEchestFarmer(true);
            Module BetterEchestFarmer = Modules.get().get(EchestFarmer.class);
            if (!BetterEchestFarmer.isActive()) {
                state.setWasEchestFarmerActive(true);
                BetterEchestFarmer.toggle();
            }
        }
    }

    public static void handlePostEchestFarming() {
        HighwayState state = HighwayState.get();
        if (!getIsEchestFarming() && state.isWasEchestFarmerActive()) {

            if (target != null && mc.level.getBlockState(target).getBlock() == Blocks.ENDER_CHEST) {
                debug("Attempting to break incorrect block...");
                BlockUtils.breakBlock(target, true);
                return;
            }

            if (isGatheringItems()) return;
            else gatherItem(Items.OBSIDIAN, false);

            state.setProcessingEchestFarmer(false);
            state.setWasEchestFarmerActive(false);
        }
    }

    public static void handleCardinalPaving() {
        assert mc.player != null && mc.level != null;
        HighwayState state = HighwayState.get();
        if (state.getPlayerDirection() == null || state.getPlayerX() == null || state.getPlayerY() == null || state.getPlayerZ() == null) return;

        // Recover onto the highway if the player fell / spleefed itself off its paving level.
        if (handleStuckRecovery(state)) return;

        Module BetterEChestFarmer = Modules.get().get(EchestFarmer.class);
        Map<String, Boolean> conditions = new LinkedHashMap<>();
        conditions.put("BetterEchestFarmer", BetterEChestFarmer.isActive());
        conditions.put("Gathering Items", isGatheringItems());
        conditions.put("Removing Lava", isRemovingLavaSources());
        if (BetterEChestFarmer.isActive()
            || isGatheringItems()
            || (isRemovingLavaSources())
        ) {
            toggleAutoWalk(false);
            for (Map.Entry<String, Boolean> entry : conditions.entrySet()) {
                if (entry.getValue()) {
                    debug(entry.getKey() + " was triggered.");
                }
            }
            return;
        }

        // check if the player is correctly aligned on the highway when breaking, eating or attacking mobs to prevent it from getting stuck
        if (isBreakingBehindOrBeside() || isEating() || isAttacking() || currentlyEchestFarming) {
            stopAutoBounce();
            toggleAutoWalk(false);
        }

        if (getAdvancedSourceRemover()) handleLavaBlockages();

        // --- Auto-bounce management (Semi cardinal) ---
        if (getAutoBounce() && getMode() == Mode.Semi) {
            if (bounceCooldownTicks > 0) {
                bounceCooldownTicks--;
                return;
            }
            boolean interrupted = isBreakingBehindOrBeside() || isEating() || isAttacking()
                || currentlyEchestFarming || isGatheringItems() || isRemovingLavaSources()
                || BetterEChestFarmer.isActive() || PathingHelper.isPathing();
            if (!interrupted && isHighwayClearForBounce(true, getBounceDistanceCheck())) {
                startAutoBounce();
            } else {
                stopAutoBounce();
            }
            if (autoBounceActive) { lockYaw(); return; }
        }

        if (getMode() == Mode.Semi) {
            alignToCardinal();
            stopPlayerFromColliding();
            lockRotation();
            alignPlayerOnCardinal();
        }

        BlockPos[] positions = getCardinalPositions(2, 3, getPlaceLeftRails(), getPlaceRightRails());

        // Clear the nuker queue BEFORE spleefing so the break target that spleefEntities
        // queues in nukerPositions survives the repopulate (and early returns) below.
        if (HWB.toggleKekNuker.get()) nukerPositions.clear();

        state.setSpleefing(false);
        spleefEntities(positions);

        List<Block> blacklistedBlocks = getBlacklist();
        state.setFoundMissingBlock(false);
        BlockPos nonObsidianBlock = null;
        boolean foundBlockage = false;
        BlockPos blockage = null;

        if (getMode() == Mode.Semi) {
            for (BlockPos currentPos : getCardinalPositions(-3, 5, getPlaceLeftRails(), getPlaceRightRails())) {
                Block block = mc.level.getBlockState(currentPos).getBlock();
                if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;

                if (block != getPavementBlock() && StatsHandler.getDistanceTravelled() > 10) {
                    if (!blacklistedBlocks.contains(block)) {
                        state.setFoundMissingBlock(true);
                        nonObsidianBlock = currentPos;
                        break;
                    }
                }
            }

            if (getPaveCeiling()) {
                for (BlockPos currentPos : getCardinalCeilingPositions(-3, 4, getPlaceLeftRails(), getPlaceRightRails())) {
                    Block block = mc.level.getBlockState(currentPos).getBlock();
                    if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;
                    if (block == Blocks.BEDROCK) continue;

                    if (block == Blocks.AIR && StatsHandler.getDistanceTravelled() > 10) {
                        if (!blacklistedBlocks.contains(block)) {
                            state.setFoundMissingBlock(true);
                            nonObsidianBlock = currentPos;
                            break;
                        }
                    }
                }
            }

            for (BlockPos currentPos : getDiggingBlocksBehindPlayer()) {
                Block block = mc.level.getBlockState(currentPos).getBlock();

                if (!(block instanceof AirBlock) && StatsHandler.getDistanceTravelled() > 10) {
                    if (!blacklistedBlocks.contains(block)) {
                        foundBlockage = true;
                        blockage = currentPos;
                        break;
                    }
                }
            }
        }

        if (foundBlockage) {
            toggleAutoWalk(false);
            debug("Detected blockage behind player... %s", mc.level.getBlockState(blockage).getBlock().getName());
            assert blockage != null;

            BlockPos baritoneGoal = switch (getPlayerInitialDirection()) {
                case NORTH -> new BlockPos(state.getPlayerX(), state.getPlayerY(), blockage.getZ() + 2);
                case EAST -> new BlockPos(blockage.getX() - 2, state.getPlayerY(), state.getPlayerZ());
                case SOUTH -> new BlockPos(state.getPlayerX(), state.getPlayerY(), blockage.getZ() - 2);
                case WEST -> new BlockPos(blockage.getX() + 2, state.getPlayerY(), state.getPlayerZ());
                default -> new BlockPos(state.getPlayerX(), state.getPlayerY(), state.getPlayerZ());
            };
            PathingHelper.pathTo(baritoneGoal);
            return;
        }

        if (state.isFoundMissingBlock()) {
            toggleAutoWalk(false);
            debug("Found missing block, going back...");
            assert (nonObsidianBlock != null);

            BlockPos baritoneGoal = switch (getPlayerInitialDirection()) {
                case NORTH, SOUTH -> new BlockPos(state.getPlayerX(), state.getPlayerY(), nonObsidianBlock.getZ());
                case EAST, WEST -> new BlockPos(nonObsidianBlock.getX(), state.getPlayerY(), state.getPlayerZ());
                default -> new BlockPos(nonObsidianBlock.getX(), state.getPlayerY(), nonObsidianBlock.getZ());
            };
            PathingHelper.pathTo(baritoneGoal);
        }

        if (HWB.toggleKekNuker.get()) {
            for (BlockPos pos : positions) {
                Block block = mc.level.getBlockState(pos).getBlock();

                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;

                if (cannotPlaceOrBreak(pos, getPavementBlock())) nukerPositions.add(pos.immutable());
            }
            for (BlockPos pos : getCardinalNukerPositions(3, 2)) {
                Block block = mc.level.getBlockState(pos).getBlock();
                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if (cannotPlaceOrBreak(pos, Blocks.AIR)) nukerPositions.add(pos.immutable());
            }
        }
        state.setPlacingBlocks(false);

        // Handle block placing
        handleBlockPlacing(positions, false);

        if (getPaveCeiling()) handleBlockPlacing(getCardinalCeilingPositions(2, 2, getPlaceLeftRails(), getPlaceRightRails()), false);

        if (!state.isPlacingBlocks() || !state.isNeedsToStop()
            || !state.isFoundMissingBlock() || !isBreakingBehindOrBeside() || !state.isSpleefing()) {
            toggleAutoWalk(true);
        }
    }

    public static void handleDiagonalPaving() {
        assert mc.player != null && mc.level != null;
        HighwayState state = HighwayState.get();
        if (state.getPlayerDirection() == null || state.getPlayerX() == null || state.getPlayerY() == null || state.getPlayerZ() == null) return;

        // Recover onto the highway if the player fell / spleefed itself off its paving level.
        if (handleStuckRecovery(state)) return;

        double dx = mc.player.getBlockX() - state.getPlayerCenterPos().getX();
        double dz = mc.player.getBlockZ() - state.getPlayerCenterPos().getZ();
        //debug("x = %s, z = %s", playerX, playerZ);
        //debug("Direction: %s", getPlayerInitialDirection());

        if (Math.abs(dx) == Math.abs(dz)) {
            state.setPlayerZ(mc.player.getBlockZ());
            state.setPlayerX(mc.player.getBlockX());
            //debug("x: %s z: %s", dx, dz);
        }

        if (!isOnHighway()) {
            toggleAutoWalk(false);
            if (!PathingHelper.isPathing()) {
                if (state.getLastPlayerPos() == null && state.getFluidPos() == null) pathToHighway();
            }
        }

        Module BetterEChestFarmer = Modules.get().get(EchestFarmer.class);
        if (BetterEChestFarmer.isActive()
            || isGatheringItems()
            || (isRemovingLavaSources())
        ) {
            stopAutoBounce();
            toggleAutoWalk(false);
            return;
        }

        // check if the player is correctly aligned on the highway when breaking, eating or attacking mobs to prevent it from getting stuck
        if (isBreakingBehindOrBeside() || isEating() || isAttacking() || currentlyEchestFarming) {
            stopAutoBounce();
            toggleAutoWalk(false);
        }

        if (getAdvancedSourceRemover()) handleLavaBlockages();

        // --- Auto-bounce management (Semi diagonal) ---
        if (getAutoBounce() && getMode() == Mode.Semi) {
            if (bounceCooldownTicks > 0) {
                bounceCooldownTicks--;
                return;
            }
            boolean interrupted = isBreakingBehindOrBeside() || isEating() || isAttacking()
                || currentlyEchestFarming || isGatheringItems() || isRemovingLavaSources()
                || BetterEChestFarmer.isActive() || PathingHelper.isPathing();
            if (!interrupted && isHighwayClearForBounce(false, getBounceDistanceCheck())) {
                startAutoBounce();
            } else {
                stopAutoBounce();
            }
            if (autoBounceActive) { lockYaw(); return; }
        }

        if (getMode() == Mode.Semi) {
            alignPlayerOnDiagonal();
            stopPlayerFromColliding();
            lockRotation();
        }

        List<Block> blacklistedBlocks = getBlacklist();

        boolean foundBlockage = false;
        BlockPos blockage = null;
        if (getMode() == Mode.Semi) {
            for (BlockPos currentPos : getDiagonalNukerPositions(-2, 5)) {
                Block block = mc.level.getBlockState(currentPos).getBlock();

                if (!(block instanceof AirBlock) && getDistanceTravelled() > 10) {
                    if (!blacklistedBlocks.contains(block)) {
                        foundBlockage = true;
                        blockage = currentPos;
                        break;
                    }
                }
            }

            if (foundBlockage) {
                toggleAutoWalk(false);
                debug("Detected blockage behind player... " + BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(blockage).getBlock()).getPath());
                assert blockage != null;

                int distance = 4;
                BlockPos baritoneGoal = switch (getPlayerInitialDirection()) {
                    case NORTH_EAST -> new BlockPos(state.getPlayerX() - distance, state.getPlayerY(), state.getPlayerZ() + distance);
                    case NORTH_WEST -> new BlockPos(state.getPlayerX() + distance, state.getPlayerY(), state.getPlayerZ() + distance);
                    case SOUTH_EAST -> new BlockPos(state.getPlayerX() - distance, state.getPlayerY(), state.getPlayerZ() - distance);
                    case SOUTH_WEST -> new BlockPos(state.getPlayerX() + distance, state.getPlayerY(), state.getPlayerZ() - distance);
                    default -> new BlockPos(blockage.getX(), state.getPlayerY(), blockage.getZ());
                };
                PathingHelper.pathTo(baritoneGoal);
                return;
            }

            state.setFoundMissingBlock(false);
            BlockPos nonObsidianBlock = null;
            for (BlockPos currentPos : BlockPositions.getDiagonalPositions(-3, 4, getPlaceLeftRails(), getPlaceRightRails())) {
                Block block = mc.level.getBlockState(currentPos).getBlock();
                if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;

                if (block != getPavementBlock() && getDistanceTravelled() > 10) {
                    if (block == Blocks.CRYING_OBSIDIAN && !getReplaceCryingObsidian()) continue;
                    if (block == Blocks.BEDROCK) continue;
                    if (!blacklistedBlocks.contains(block)) {
                        state.setFoundMissingBlock(true);
                        nonObsidianBlock = currentPos;
                        break;
                    }
                }
            }

            if (getPaveCeiling()) {
                for (BlockPos currentPos : getDiagonalCeilingPositions(-3, 4, getPlaceLeftRails(), getPlaceRightRails())) {
                    Block block = mc.level.getBlockState(currentPos).getBlock();
                    if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;

                    if (block == Blocks.AIR && StatsHandler.getDistanceTravelled() > 10) {
                        if (!blacklistedBlocks.contains(block)) {
                            state.setFoundMissingBlock(true);
                            nonObsidianBlock = currentPos;
                            break;
                        }
                    }
                }
            }

            if (state.isFoundMissingBlock()) {
                toggleAutoWalk(false);
                debug("Found missing block, going back...");
                assert (nonObsidianBlock != null);
                RenderUtils.renderTickingBlock(nonObsidianBlock, Color.WHITE, Color.WHITE, ShapeMode.Lines, 0, 20, true, false);

                BlockPos baritoneGoal = switch (getPlayerInitialDirection()) {
                    case NORTH_EAST -> new BlockPos(state.getPlayerX() - 8, state.getPlayerY(), state.getPlayerZ() + 8);
                    case NORTH_WEST -> new BlockPos(state.getPlayerX() + 8, state.getPlayerY(), state.getPlayerZ() + 8);
                    case SOUTH_EAST -> new BlockPos(state.getPlayerX() - 8, state.getPlayerY(), state.getPlayerZ() - 8);
                    case SOUTH_WEST -> new BlockPos(state.getPlayerX() + 8, state.getPlayerY(), state.getPlayerZ() - 8);
                    default -> new BlockPos(nonObsidianBlock.getX(), state.getPlayerY(), nonObsidianBlock.getZ());
                };
                PathingHelper.pathTo(baritoneGoal);
                return;
            }
        }

        BlockPos[] positions = getDiagonalPositions(2, 2, getPlaceLeftRails(), getPlaceRightRails());

        // Clear the nuker queue BEFORE spleefing so the break target that spleefEntities
        // queues in nukerPositions survives the repopulate (and early returns) below.
        if (HWB.toggleKekNuker.get()) nukerPositions.clear();

        // Handle spleefing
        state.setSpleefing(false);
        spleefEntities(positions);

        if (HWB.toggleKekNuker.get()) {
            for (BlockPos pos : positions) {
                Block block = mc.level.getBlockState(pos).getBlock();

                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;

                if (cannotPlaceOrBreak(pos, getPavementBlock())) nukerPositions.add(pos.immutable());
            }
            for (BlockPos pos : getDiagonalNukerPositions(2, 1)) {
                Block block = mc.level.getBlockState(pos).getBlock();

                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if ((cannotPlaceOrBreak(pos, Blocks.AIR))) nukerPositions.add(pos.immutable());
            }
        }

        // Handle block placing
        state.setPlacingBlocks(false);
        handleBlockPlacing(positions, false);

        BlockPos[] ceilingPositions = getDiagonalCeilingPositions(2, 1, getPlaceLeftRails(), getPlaceRightRails());

        if (getPaveCeiling()) {
            for (BlockPos pos : ceilingPositions) {
                if (inRange(pos) && BlockUtils.canPlace(pos, true)) toggleAutoWalk(false);
            }
            handleBlockPlacing(ceilingPositions, false);
        }

        if (!state.isPlacingBlocks() || !state.isNeedsToStop()
            || !state.isFoundMissingBlock() || !isBreakingBehindOrBeside() || !state.isSpleefing()) {
            toggleAutoWalk(true);
        }
    }

    public static void handleCardinalDigging() {
        if (mc.player == null || mc.level == null) return;
        HighwayState state = HighwayState.get();

        if (isGatheringItems()
            || isEating()
            || currentlyEchestFarming
            || isAttacking()
            || (isRemovingLavaSources() && Modules.get().get("source-remover").isActive())
        ) {
            toggleAutoWalk(false);
            return;
        }

        if (mc.player.getY() < state.getPlayerY()) {
            toggleAutoWalk(false);
        }

        if (getAdvancedSourceRemover()) handleLavaBlockages();
        lockRotation();
        alignPlayerOnCardinal();
        stopPlayerFromColliding();

        if (getScaffoldMode() != ScaffoldMode.Disabled) {
            if (checkInventoryForItem(getScaffoldBlock().asItem()) == null) {
                state.setReturnPos(mc.player.blockPosition());
                findAndPickupItem(getScaffoldBlock().asItem());
                return;

            } else // Once collected, go back to original position (if provided)
                if (state.getReturnPos() != null && checkInventoryForItem(getScaffoldBlock().asItem()) != null) {
                    PathingHelper.pathTo(state.getReturnPos());
                }
                state.setReturnPos(null);
                if (PathingHelper.isPathing()) return;
        }

        if (getScaffoldMode() == ScaffoldMode.Full) {
            handleBlockPlacing(BlockPositions.getCardinalPositions(3, 2, getScaffoldLeftRail(), getScaffoldRightRail()), true);
        }
        if (getScaffoldMode() == ScaffoldMode.Simple) {
            handleSimpleScaffolding();
        }

        for (BlockPos currentPos : BlockPositions.getCardinalNukerPositions(3, 1)) {
            BlockState blockState = mc.level.getBlockState(currentPos);
            if (!(mc.level.getBlockState(currentPos).getBlock() instanceof AirBlock)) {
                if (blockState.getBlock() == Blocks.NETHER_PORTAL || blockState.getBlock() == Blocks.BEDROCK) continue;
                if (cannotPlaceOrBreak(currentPos, Blocks.AIR)) nukerPositions.add(currentPos.immutable());
            }
        }

        for (BlockPos currentPos : BlockPositions.getDiggingBlocksBehindPlayer()) {
            if (!(mc.level.getBlockState(currentPos).getBlock() instanceof AirBlock) && distanceTravelled > 5) {

                // Skip if adjacent to any lava
                boolean hasLavaNeighbor = false;
                for (Direction direction : Direction.values()) {
                    BlockPos neighborPos = currentPos.relative(direction);
                    FluidState neighborFluid = mc.level.getFluidState(neighborPos);
                    if (neighborFluid.getType() == Fluids.LAVA) {
                        hasLavaNeighbor = true;
                        break;
                    }
                }
                if (hasLavaNeighbor) continue;
                toggleAutoWalk(false);

                int[] goal = switch (getPlayerInitialDirection()) {
                    case NORTH, SOUTH -> new int[]{state.getPlayerX(), currentPos.getZ()};
                    case EAST, WEST -> new int[]{currentPos.getX(), state.getPlayerZ()};
                    default -> new int[]{currentPos.getX(), currentPos.getZ()};
                };
                PathingHelper.pathToXZ(goal[0], goal[1]);

                return;
            }
            toggleAutoWalk(true);
        }
    }

    public static void handleDiagonalDigging() {
        if (mc.player == null || mc.level == null) return;
        HighwayState state = HighwayState.get();
        if (state.getPlayerCenterPos() == null) {
            error("Set player center using .center");
            disableHighwayBuilder();
            return;
        }

        double dx = mc.player.getBlockX() - state.getPlayerCenterPos().getX();
        double dz = mc.player.getBlockZ() - state.getPlayerCenterPos().getZ();

        if (Math.abs(dx) == Math.abs(dz)) {
            state.setPlayerX(mc.player.getBlockX());
            state.setPlayerZ(mc.player.getBlockZ());
        }

        List<Block> nukerBlacklist = getBlacklist();

        Map<String, Boolean> conditions = new LinkedHashMap<>();
        conditions.put("Gathering Items", isGatheringItems());
        conditions.put("Removing Lava", isRemovingLavaSources());
        conditions.put("Eating", isEating());
        if (isEating()
            || isGatheringItems()
            || (isRemovingLavaSources())
            || isAttacking()
        ) {
            toggleAutoWalk(false);
            for (Map.Entry<String, Boolean> entry : conditions.entrySet()) {
                if (entry.getValue()) {
                    debug(entry.getKey() + " was triggered.");
                }
            }
            return;
        }

        if (getAdvancedSourceRemover()) handleLavaBlockages();
        lockRotation();
        alignPlayerOnDiagonal();
        stopPlayerFromColliding();

        if (getScaffoldMode() == ScaffoldMode.Full) {
            if(checkInventoryForItem(Items.NETHERRACK) == null) findAndPickupItem(Items.NETHERRACK);
            handleBlockPlacing(BlockPositions.getDiagonalPositions(2, 1, getPlaceLeftRails(), getPlaceRightRails()), true);
        }
        if (getScaffoldMode() == ScaffoldMode.Simple) {
            if(checkInventoryForItem(Items.NETHERRACK) == null) findAndPickupItem(Items.NETHERRACK);
            handleSimpleScaffolding();
        }

        // in case the player is breaking a block that isn't insta-mine-able
        if(isBreakingBehindOrBeside()) return;

        if (stopPlayerFromFalling()) {
            debug("Placing block so player doesn't fall...");
            toggleAutoWalk(false);
            return;
        }

        for (BlockPos currentPos : BlockPositions.getDiagonalNukerPositions(3, 1)) {
            BlockState blockState = mc.level.getBlockState(currentPos);
            if (!(mc.level.getBlockState(currentPos).getBlock() instanceof AirBlock)) {
                if (blockState.getBlock() == Blocks.NETHER_PORTAL || blockState.getBlock() == Blocks.BEDROCK) continue;
                if (cannotPlaceOrBreak(currentPos, Blocks.AIR)) nukerPositions.add(currentPos.immutable());
            }
        }

        for (BlockPos currentPos : BlockPositions.getDiagonalNukerPositions(-2, 5)) {
            if (!(mc.level.getBlockState(currentPos).getBlock() instanceof AirBlock) && distanceTravelled > 5) {
                // Skip if adjacent to any lava
                boolean hasLavaNeighbor = false;
                for (Direction direction : Direction.values()) {
                    BlockPos neighborPos = currentPos.relative(direction);
                    FluidState neighborFluid = mc.level.getFluidState(neighborPos);
                    if (neighborFluid.getType() == Fluids.LAVA) {
                        hasLavaNeighbor = true;
                        break;
                    }
                }
                if (hasLavaNeighbor) continue;
                if(nukerBlacklist.contains(mc.level.getBlockState(currentPos).getBlock())) continue;

                debug("Detected obstruction behind player... " + BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(currentPos).getBlock()).getPath() + "at %s %s %s", currentPos.getX(), currentPos.getY(), currentPos.getZ());
                toggleAutoWalk(false);
                // X = Z on diagonal line so we pathfind back so our nuker is still active && aligned
                PathingHelper.pathToXZ(currentPos.getX(), currentPos.getX());
                return;
            }
            toggleAutoWalk(true);
        }
    }

    // -----------------------------------------------------------------------
    // Leg-end turning helpers (ring roads + diamond legs)
    // -----------------------------------------------------------------------

    /** How many blocks before the corner to start the approach (stop paving, use Baritone). */
    private static final int LEG_APPROACH_DIST = 2;
    /** Within this many blocks of the corner → execute the turn. */
    private static final int LEG_REACH_DIST    = 1;

    /**
     * True when the player is within LEG_APPROACH_DIST blocks of the end of this leg.
     * Only meaningful for RING and DIAMOND categories.
     */
    private static boolean isNearLegEnd(HighwayDetector.DetectedHighway d, int px, int pz) {
        double D = Math.abs(d.axisValue);
        double K = d.axisValue;
        switch (d.direction) {
            case EAST:  return px >=  D - LEG_APPROACH_DIST;
            case WEST:  return px <= -D + LEG_APPROACH_DIST;
            case NORTH: return pz <= -D + LEG_APPROACH_DIST;
            case SOUTH: return pz >=  D - LEG_APPROACH_DIST;
            // NE-SW (x+z=K): NE approaches Z=0 if K>0, X=0 if K<0
            case NORTH_EAST: return K > 0 ? pz <=  LEG_APPROACH_DIST : px >= -LEG_APPROACH_DIST;
            case SOUTH_WEST: return K > 0 ? px <=  LEG_APPROACH_DIST : pz >= -LEG_APPROACH_DIST;
            // NW-SE (x-z=K): NW approaches X=0 if K>0, Z=0 if K<0
            case NORTH_WEST: return K > 0 ? px <=  LEG_APPROACH_DIST : pz <=  LEG_APPROACH_DIST;
            case SOUTH_EAST: return K > 0 ? pz >= -LEG_APPROACH_DIST : px >= -LEG_APPROACH_DIST;
            default: return false;
        }
    }

    /** Integer block coordinates of the corner that terminates this leg. */
    private static int[] getLegEndCorner(HighwayDetector.DetectedHighway d) {
        int D  = (int) Math.abs(d.axisValue);
        int K  = (int) d.axisValue;
        int ax = (int) d.axisValue;   // perpendicular axis value (ring)
        switch (d.direction) {
            case EAST:  return new int[]{ D,  ax };
            case WEST:  return new int[]{ -D, ax };
            case NORTH: return new int[]{ ax, -D };
            case SOUTH: return new int[]{ ax,  D };
            // x+z=K: endpoints at (K,0) and (0,K)
            case NORTH_EAST: return K > 0 ? new int[]{ K, 0 } : new int[]{ 0, K };
            case SOUTH_WEST: return K > 0 ? new int[]{ 0, K } : new int[]{ K, 0 };
            // x-z=K: endpoints at (K,0) and (0,-K)
            case NORTH_WEST: return K > 0 ? new int[]{ 0, -K } : new int[]{ K,  0 };
            case SOUTH_EAST: return K > 0 ? new int[]{ K,  0 } : new int[]{ 0, -K };
            default: return null;
        }
    }

    /**
     * Direction to travel on the next leg after the corner.
     *
     * Ring: always turn inward (toward origin).
     * Diamond: NE/SW share a table keyed on K-sign; NW/SE share another.
     *   K>0 → CW leg ending, K<0 → CCW leg ending (determined by geometry).
     */
    private static Direction8 getNextLegDirection(HighwayDetector.DetectedHighway d) {
        boolean pos = d.axisValue > 0;
        switch (d.direction) {
            case EAST: case WEST:   return pos ? NORTH : SOUTH;
            case NORTH: case SOUTH: return pos ? WEST  : EAST;
            // NE and SW always produce the same next direction for the same K-sign
            case NORTH_EAST: case SOUTH_WEST: return pos ? NORTH_WEST : SOUTH_EAST;
            // NW and SE always produce the same next direction for the same K-sign
            case NORTH_WEST: case SOUTH_EAST: return pos ? SOUTH_WEST : NORTH_EAST;
            default: return null;
        }
    }

    /**
     * Called each tick during Auto mode for RING and DIAMOND highways.
     * Returns true while the transition is active (suppresses normal paving).
     *
     * Phase 1 (approaching): stop auto-walk, Baritone to corner.
     * Phase 2 (at corner):   re-detect new leg, commit to state, snap rotation.
     */
    private static boolean handleLegTransition(HighwayDetector.DetectedHighway detected,
                                                HighwayState state) {
        assert mc.player != null;
        int px = mc.player.getBlockX();
        int pz = mc.player.getBlockZ();
        if (state.getPlayerY() == null) return false;
        int py = state.getPlayerY();

        if (!isNearLegEnd(detected, px, pz)) return false;

        int[] corner = getLegEndCorner(detected);
        if (corner == null) return false;
        int cx = corner[0], cz = corner[1];

        double dist = Math.hypot(px - cx, pz - cz);
        if (dist > LEG_REACH_DIST) {
            // Navigate to the corner, suppress paving in the meantime
            toggleAutoWalk(false);
            PathingHelper.pathTo(cx, py, cz);
            return true;
        }

        // At the corner — execute the turn
        Direction8 nextDir = getNextLegDirection(detected);
        if (nextDir == null) return false;

        HighwayDetector.DetectedHighway newDetected =
                HighwayDetector.detect(mc.player.getBlockX(), mc.player.getBlockZ(), py, nextDir);
        if (newDetected == null) return false; // retry next tick

        state.setDetectedHighway(newDetected);
        state.setPlayerDirection(newDetected.direction);
        state.setPlayerStartX(newDetected.startX);
        state.setPlayerStartZ(newDetected.startZ);
        state.setAlignmentX(newDetected.alignX);
        state.setAlignmentZ(newDetected.alignZ);
        state.setPlayerX(mc.player.getBlockX());
        state.setPlayerZ(mc.player.getBlockZ());
        lockRotation(); // snaps yaw to newDetected.direction via state.getPlayerDirection()
        return true;    // suppress paving for this tick while state settles
    }

    // -----------------------------------------------------------------------
    // Auto-bounce state

    private static boolean autoBounceActive    = false;
    private static int     bounceCooldownTicks = 0;

    /** Ticks to wait after stopping bounce before resuming normal paving (lets the player land). */
    private static final int BOUNCE_COOLDOWN   = 20;
    /** Blocks before a ring/diamond leg end to stop bouncing, allowing deceleration and turn. */
    private static final int BOUNCE_LEG_MARGIN = 32;

    public static boolean isAutoBouncing() { return autoBounceActive; }

    /** Returns true if every floor position in [0..distance] ahead is the pavement block
     *  and every tunnel-clearance position is air (no blockages). */
    private static boolean isHighwayClearForBounce(boolean isCardinal, int distance) {
        if (mc.level == null) return false;
        List<Block> blacklist = getBlacklist();

        BlockPos[] floor = isCardinal
            ? getCardinalPositions(distance, 1, getPlaceLeftRails(), getPlaceRightRails())
            : getDiagonalPositions(distance, 1, getPlaceLeftRails(), getPlaceRightRails());
        for (BlockPos pos : floor) {
            Block block = mc.level.getBlockState(pos).getBlock();
            if (blacklist.contains(block)) continue;
            if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;
            if (block == Blocks.BEDROCK) continue;
            if (block != getPavementBlock()) return false;
        }

        BlockPos[] tunnel = isCardinal
            ? getCardinalNukerPositions(distance, 1)
            : getDiagonalNukerPositions(distance, 1);
        for (BlockPos pos : tunnel) {
            Block block = mc.level.getBlockState(pos).getBlock();
            if (blacklist.contains(block)) continue;
            if (block == Blocks.BEDROCK || block == Blocks.NETHER_PORTAL) continue;
            if (!mc.level.getBlockState(pos).isAir()) return false;
        }
        return true;
    }

    /** True when the player is within BOUNCE_LEG_MARGIN blocks of the leg end for ring/diamond. */
    private static boolean isBounceBlockedByLegEnd(HighwayDetector.DetectedHighway d) {
        if (mc.player == null) return false;
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        double D = Math.abs(d.axisValue), K = d.axisValue;
        int m = BOUNCE_LEG_MARGIN;
        return switch (d.direction) {
            case EAST        -> px >=  D - m;
            case WEST        -> px <= -D + m;
            case NORTH       -> pz <= -D + m;
            case SOUTH       -> pz >=  D - m;
            case NORTH_EAST  -> K > 0 ? pz <=  m : px >= -m;
            case SOUTH_WEST  -> K > 0 ? px <=  m : pz >= -m;
            case NORTH_WEST  -> K > 0 ? px <=  m : pz <=  m;
            case SOUTH_EAST  -> K > 0 ? pz >= -m : px >= -m;
            default          -> false;
        };
    }

    private static void startAutoBounce() {
        if (autoBounceActive) return;
        if (mc.player == null) return;

        // KekBounce requires an elytra; without one bounceCheck() always returns false
        // and the player would just stand still while paving is also skipped.
        boolean hasElytra = false;
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            if (mc.player.getInventory().getItem(i).getItem() == Items.ELYTRA) {
                hasElytra = true;
                break;
            }
        }
        if (!hasElytra) return;

        setModuleSetting(KekBounce.class, "mode", KekBounce.Mode.Simple);
        Module kekBounce = Modules.get().get(KekBounce.class);
        if (!kekBounce.isActive()) kekBounce.toggle();
        autoBounceActive    = true;
        bounceCooldownTicks = 0;
    }

    public static void stopAutoBounce() {
        if (!autoBounceActive) return;
        Module kekBounce = Modules.get().get(KekBounce.class);
        if (kekBounce.isActive()) kekBounce.toggle();
        autoBounceActive    = false;
        bounceCooldownTicks = BOUNCE_COOLDOWN;
    }

    /** Resets all bounce state — call when HighwayBuilder deactivates so stale flags
     *  don't block the next activation. */
    public static void resetBounceState() {
        autoBounceActive    = false;
        bounceCooldownTicks = 0;
        recoveringToHighway = false;
        offHighwayTicks     = 0;
        recoveryRepathTicks = 0;
    }

    // -----------------------------------------------------------------------
    // Self-recovery — get the player back onto the highway if it falls off or spleefs the
    // block out from under itself and ends up at the wrong Y level.

    private static boolean recoveringToHighway = false;
    private static int     offHighwayTicks     = 0;
    private static int     recoveryRepathTicks = 0;

    /** Ticks the player must be off its paving Y before recovery engages (debounces jumps/steps). */
    private static final int OFF_HIGHWAY_TRIGGER_TICKS = 15;
    /** Ticks between re-issuing the recovery goal while still off the highway. */
    private static final int RECOVERY_REPATH_INTERVAL  = 40;
    /** Horizontal radius (blocks) to search for existing pavement to return to. */
    private static final int RECOVERY_SEARCH_RANGE      = 24;

    /**
     * Detects when the player is no longer at its paving Y level — the reliable signature of
     * having fallen or spleefed itself into a hole — and pathfinds it back onto the highway.
     * Returns true while recovery is in progress; callers should skip paving for that tick.
     */
    public static boolean handleStuckRecovery(HighwayState state) {
        if (mc.player == null || mc.level == null) return false;
        if (state.getPlayerY() == null || state.getPlayerDirection() == null) return false;

        // Don't fight subsystems that legitimately move the player or own movement/inventory
        // (restock teleports, echest farming, item gathering, lava clearing). Reset the
        // debounce and abandon any in-progress recovery so their own logic can take over.
        Module echestFarmer = Modules.get().get(EchestFarmer.class);
        if (echestFarmer.isActive() || isGatheringItems() || isRemovingLavaSources()
            || currentlyEchestFarming || state.isLowOnMaterials()
            || state.isShulkerRestocking() || state.isItemRestocking()
            || state.isPostRestocking()) {
            offHighwayTicks     = 0;
            recoveringToHighway = false;
            return false;
        }

        // While an elytra bounce owns movement (or during the post-bounce settle window) the
        // player's Y is managed by KekBounce, so a transient offset there is not "stuck".
        if (autoBounceActive || bounceCooldownTicks > 0) {
            if (!recoveringToHighway) { offHighwayTicks = 0; return false; }
        }

        int     targetY    = state.getPlayerY();
        boolean atCorrectY = mc.player.getBlockY() == targetY;

        if (!recoveringToHighway) {
            if (atCorrectY) { offHighwayTicks = 0; return false; }
            // Off the paving level — debounce brief jumps/step-ups before committing.
            if (++offHighwayTicks < OFF_HIGHWAY_TRIGGER_TICKS) return false;

            recoveringToHighway = true;
            recoveryRepathTicks = 0;
            stopAutoBounce();
            toggleAutoWalk(false);
            debug("Fell off the highway (Y %s != %s) — pathing back...", mc.player.getBlockY(), targetY);
        }

        // Recovered: back at the paving Y and standing on solid ground again.
        if (atCorrectY && mc.player.onGround()) {
            recoveringToHighway = false;
            offHighwayTicks     = 0;
            if (PathingHelper.isPathing()) PathingHelper.cancel();
            debug("Back on the highway — resuming paving.");
            return false;
        }

        // Still recovering — (re)issue the goal periodically in case the first target became
        // unreachable or the player drifted while climbing back.
        if (recoveryRepathTicks <= 0) {
            setRecoveryGoal(state, targetY);
            recoveryRepathTicks = RECOVERY_REPATH_INTERVAL;
        } else {
            recoveryRepathTicks--;
        }
        return true;
    }

    /** Points Baritone at the nearest already-built pavement at the paving Y; if none is
     *  nearby, falls back to the last centerline anchor so the player climbs back to the lane. */
    private static void setRecoveryGoal(HighwayState state, int targetY) {
        BlockPos nearest = findNearestHighwayStand(targetY, RECOVERY_SEARCH_RANGE);
        if (nearest != null) {
            PathingHelper.pathTo(nearest);
            return;
        }
        if (state.getPlayerX() != null && state.getPlayerZ() != null) {
            PathingHelper.pathTo(state.getPlayerX(), targetY, state.getPlayerZ());
        }
    }

    /** Nearest standable position (feet at targetY, floor is our pavement, 2 blocks of head
     *  clearance) within {@code range}, or null if none exists nearby. */
    private static BlockPos findNearestHighwayStand(int targetY, int range) {
        if (mc.player == null || mc.level == null) return null;
        BlockPos p = mc.player.blockPosition();
        Block pavement = getPavementBlock();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int x = -range; x <= range; x++) {
            for (int z = -range; z <= range; z++) {
                BlockPos stand = new BlockPos(p.getX() + x, targetY, p.getZ() + z);
                if (mc.level.getBlockState(stand.below()).getBlock() != pavement) continue;
                if (!mc.level.getBlockState(stand).isAir()) continue;
                if (!mc.level.getBlockState(stand.above()).isAir()) continue;
                double distSq = p.distSqr(stand);
                if (distSq < bestDistSq) { bestDistSq = distSq; best = stand; }
            }
        }
        return best;
    }

    // -----------------------------------------------------------------------

    public static void handleAutomatedPaving() {
        assert mc.player != null && mc.level != null;
        HighwayState state = HighwayState.get();
        if (state.getPlayerY() == null || state.getPlayerDirection() == null) return;

        HighwayDetector.DetectedHighway detected = state.getDetectedHighway();
        if (detected == null) return;

        // Recover onto the highway if the player fell / spleefed itself off its paving level.
        if (handleStuckRecovery(state)) return;

        boolean isCardinal = detected.type == HighwayType.Cardinal;
        boolean isRingOrDiamond = detected.category == HighwayDetector.HighwayCategory.RING
            || detected.category == HighwayDetector.HighwayCategory.DIAMOND;

        // Leg-end turning for ring roads and diamond legs — stop bounce before turn
        if (isRingOrDiamond && handleLegTransition(detected, state)) {
            stopAutoBounce();
        }

        Module betterEChestFarmer = Modules.get().get(EchestFarmer.class);
        if (betterEChestFarmer.isActive() || isGatheringItems() || isRemovingLavaSources()) {
            stopAutoBounce();
            toggleAutoWalk(false);
            return;
        }

        if (isBreakingBehindOrBeside() || isEating() || isAttacking() || currentlyEchestFarming) {
            stopAutoBounce();
            toggleAutoWalk(false);
        }

        if (getAdvancedSourceRemover()) handleLavaBlockages();

        // --- Auto-bounce management ---
        if (getAutoBounce()) {
            if (bounceCooldownTicks > 0) {
                // Waiting for player to land after bounce stopped; skip paving this tick
                bounceCooldownTicks--;
                return;
            }

            boolean nearLegEnd = isRingOrDiamond && isBounceBlockedByLegEnd(detected);
            boolean interrupted = isBreakingBehindOrBeside() || isEating() || isAttacking()
                || currentlyEchestFarming || isGatheringItems() || isRemovingLavaSources()
                || betterEChestFarmer.isActive() || PathingHelper.isPathing();

            if (!nearLegEnd && !interrupted && isHighwayClearForBounce(isCardinal, getBounceDistanceCheck())) {
                startAutoBounce();
            } else {
                stopAutoBounce();
            }

            // KekBounce drives movement when bouncing — skip alignment and paving
            if (autoBounceActive) {
                lockYaw();
                toggleAutoWalk(false);
                return; }
        }

        // Alignment — mirrors Semi mode for each highway type
        if (isCardinal) {
            // alignToCardinal() is intentionally omitted: it was designed for Semi mode where
            // alignmentZ == the player's starting Z, and it uses a Baritone GoalBlock whose X
            // shifts every tick, causing erratic paths especially when travelling in the negative
            // direction. alignPlayerOnCardinal() handles all A/D key corrections cleanly.
            stopPlayerFromColliding();
            lockRotation();
            alignPlayerOnCardinal();
        } else {
            // Advance the playerX/Z anchor only when the player is on the correct diagonal
            // K-value. Using |dx|==|dz| from the start position is insufficient: a position
            // like (startX+1, startZ+1) satisfies |dx|==|dz| but x+z != K for K != 2*startX+2,
            // which would drift the anchor off the diagonal.
            boolean isNESW = (state.getPlayerDirection() == NORTH_EAST || state.getPlayerDirection() == SOUTH_WEST);
            int playerDiagVal = isNESW
                ? mc.player.getBlockX() + mc.player.getBlockZ()
                : mc.player.getBlockX() - mc.player.getBlockZ();
            if (playerDiagVal == (int) detected.axisValue) {
                state.setPlayerX(mc.player.getBlockX());
                state.setPlayerZ(mc.player.getBlockZ());
            }
            alignPlayerOnDiagonal();
            stopPlayerFromColliding();
            lockRotation();
        }

        // All positions for the paving pass (pavement floor + rails)
        BlockPos[] allPositions = isCardinal
            ? getCardinalPositions(Manager.highwayForwardRange.get(), 2, getPlaceLeftRails(), getPlaceRightRails())
            : getDiagonalPositions(Manager.highwayForwardRange.get(), 2, getPlaceLeftRails(), getPlaceRightRails());

        // Split into positions we will place vs. intersection zones we must keep clear
        List<BlockPos> placePositions = new ArrayList<>();
        List<BlockPos> clearPositions = new ArrayList<>();

        for (BlockPos pos : allPositions) {
            if (pos.getY() == state.getPlayerY() && HighwayDetector.isRailSuppressed(pos, detected)) {
                // Only queue for clearing if the position is inside our own pavement.
                // If it's our rail slot (outside the pavement) that happens to land on a
                // crossing highway's rail, that rail doesn't obstruct us — skip it entirely
                // so we neither place our rail nor remove the crossing highway's rail there.
                if (HighwayDetector.isWithinPavementFootprint(pos, detected)) {
                    clearPositions.add(pos);
                }
            } else {
                placePositions.add(pos);
            }
        }

        // Clear the nuker queue BEFORE spleefing: spleefEntities queues its break target in
        // nukerPositions, so clearing afterwards (as the repopulate below used to) would wipe
        // it before KekNuker ever reads it. Clearing here lets the spleef target survive both
        // the repopulate and any early return above.
        if (HWB.toggleKekNuker.get()) nukerPositions.clear();

        state.setSpleefing(false);
        spleefEntities(allPositions);

        // Nuker — obstructions in the tunnel + blocks that need replacing + clear intersection slots
        if (HWB.toggleKekNuker.get()) {
            for (BlockPos pos : placePositions) {
                Block block = mc.level.getBlockState(pos).getBlock();
                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if (!getReplaceCryingObsidian() && block == Blocks.CRYING_OBSIDIAN) continue;
                if (cannotPlaceOrBreak(pos, getPavementBlock())) nukerPositions.add(pos.immutable());
            }

            BlockPos[] tunnelClear = isCardinal
                ? getCardinalNukerPositions(Manager.highwayForwardRange.get(), 1)
                : getDiagonalNukerPositions(Manager.highwayForwardRange.get(), 1);
            for (BlockPos pos : tunnelClear) {
                Block block = mc.level.getBlockState(pos).getBlock();
                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if (cannotPlaceOrBreak(pos, Blocks.AIR)) nukerPositions.add(pos.immutable());
            }

            // Intersection slots — any block here blocks crossing traffic, break it
            for (BlockPos pos : clearPositions) {
                Block block = mc.level.getBlockState(pos).getBlock();
                if (block == Blocks.NETHER_PORTAL || block == Blocks.BEDROCK) continue;
                if (cannotPlaceOrBreak(pos, Blocks.AIR)) nukerPositions.add(pos.immutable());
            }
        }

        // Block placing — pavement floor + non-suppressed rail slots only
        state.setPlacingBlocks(false);
        handleBlockPlacing(placePositions.toArray(new BlockPos[0]), false);

        if (getPaveCeiling()) {
            BlockPos[] ceilingPositions = isCardinal
                ? getCardinalCeilingPositions(Manager.highwayForwardRange.get(), 2, getPlaceLeftRails(), getPlaceRightRails())
                : getDiagonalCeilingPositions(Manager.highwayForwardRange.get(), 1, getPlaceLeftRails(), getPlaceRightRails());
            handleBlockPlacing(ceilingPositions, false);
        }

        if (!state.isPlacingBlocks() || !state.isNeedsToStop() || !isPlacingBehindOrBeside()
            || !state.isFoundMissingBlock() || !isBreakingBehindOrBeside() || !state.isPlacingBlocks()) {
            toggleAutoWalk(true);
        }
    }
}
