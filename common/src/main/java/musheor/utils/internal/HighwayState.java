// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils.internal;

import musheor.utils.system.MusheorSystem;
import net.minecraft.util.math.BlockPos;
import musheor.utils.RestockType;
import musheor.utils.WorldUtils.Direction8;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


/**
 * Internal state container for highway builder operations.
 * Centralizes all mutable state for easier management and obfuscation.
 */
public class HighwayState {
    private static final HighwayState INSTANCE = new HighwayState();

    // Player position tracking
    private MusheorSystem.PlacementType placementType;
    private boolean requireSwap;
    private Direction8 playerDirection;
    private BlockPos playerCenterPos;
    private int playerStartX;
    private int playerStartZ;
    private Integer playerX;
    private Integer playerY;
    private Integer playerZ;
    private Double alignmentX;
    private Double alignmentZ;

    // Operation flags
    private boolean hasSwitchedToFirstSlot;
    private boolean isLowOnMaterials;
    private boolean needsToStop;
    private boolean isPlacingBlocks;
    private boolean foundMissingBlock;
    private boolean isSpleefing;
    private boolean baritoneCalled;

    // Restocking state
    private boolean isShulkerRestocking;
    private boolean isItemRestocking;
    private boolean isPostRestocking;
    private boolean wasEchestFarmerActive;
    private boolean isProcessingEchestFarmer;
    private RestockType restockingType;
    private BlockPos restockingStartPosition;

    // Position tracking
    private BlockPos fluidPos;
    private BlockPos lastPlayerPos;
    private BlockPos returnPos;

    // Counters
    private int tickCounter;
    private int nonSilkPickaxeCount;
    private int pickaxeCount;

    // Statistics
    private int obsidianPlaced;
    private int obsidianMined;
    private int blocksMined;
    private int netherrackMined;
    private int echestsBroken;

    // Lifetime statistics
    private int lifetimeObsidianPlaced;
    private int lifetimeObsidianMined;
    private int lifetimeBlocksMined;
    private int lifetimeEchestsMined;
    private int lifetimeNetherrackMined;

    // Collections
    private final List<BlockPos> remainingBlocksToBreak = new ArrayList<>();
    private final List<BlockPos> placementAttempts = new ArrayList<>();
    private final List<BlockPos> blockPlaceTimeouts = new ArrayList<>();
    private final List<BlockPos> brokenBlocks = new ArrayList<>();
    private final Map<BlockPos, Integer> recentPlacementAttempts = new HashMap<>();

    // Auto-mode highway detection result
    private HighwayDetector.DetectedHighway detectedHighway;

    // Loaded data
    private List<String[]> loadedData;

    private HighwayState() {}

    public static HighwayState get() {
        return INSTANCE;
    }

    // --- Getters and Setters ---

    // The cached value is only written by the setting's onChanged and by HighwayBuilder activating,
    // so on a fresh config neither has run yet. Fall back to the setting itself rather than null.
    public MusheorSystem.PlacementType getPlacementType() {
        return placementType != null ? placementType : MusheorSystem.Manager.placementType.get();
    }
    public void setPlacementType(MusheorSystem.PlacementType type) { this.placementType = type; }

    public boolean getRequireSwap() { return requireSwap; }
    public void setRequireSwap(boolean val) { this.requireSwap = val; }

    public Direction8 getPlayerDirection() { return playerDirection; }
    public void setPlayerDirection(Direction8 dir) { this.playerDirection = dir; }

    public BlockPos getPlayerCenterPos() { return playerCenterPos; }
    public void setPlayerCenterPos(BlockPos pos) { this.playerCenterPos = pos; }

    public int getPlayerStartX() { return playerStartX; }
    public void setPlayerStartX(int x) { this.playerStartX = x; }

    public int getPlayerStartZ() { return playerStartZ; }
    public void setPlayerStartZ(int z) { this.playerStartZ = z; }

    public Integer getPlayerX() { return playerX; }
    public void setPlayerX(Integer x) { this.playerX = x; }

    public Integer getPlayerY() { return playerY; }
    public void setPlayerY(Integer y) { this.playerY = y; }

    public Integer getPlayerZ() { return playerZ; }
    public void setPlayerZ(Integer z) { this.playerZ = z; }

    public Double getAlignmentX() { return alignmentX; }
    public void setAlignmentX(Double x) { this.alignmentX = x; }

    public Double getAlignmentZ() { return alignmentZ; }
    public void setAlignmentZ(Double z) { this.alignmentZ = z; }

    public boolean isHasSwitchedToFirstSlot() { return hasSwitchedToFirstSlot; }
    public void setHasSwitchedToFirstSlot(boolean val) { this.hasSwitchedToFirstSlot = val; }

    public boolean isLowOnMaterials() { return isLowOnMaterials; }
    public void setLowOnMaterials(boolean val) { this.isLowOnMaterials = val; }

    public boolean  isNeedsToStop() { return needsToStop; }
    public void setNeedsToStop(boolean val) { this.needsToStop = val; }

    public boolean isPlacingBlocks() { return isPlacingBlocks; }
    public void setPlacingBlocks(boolean val) { this.isPlacingBlocks = val; }

    public boolean isFoundMissingBlock() { return foundMissingBlock; }
    public void setFoundMissingBlock(boolean val) { this.foundMissingBlock = val; }

    public boolean isSpleefing() { return isSpleefing; }
    public void setSpleefing(boolean val) { this.isSpleefing = val; }

    public boolean isBaritoneCalled() { return baritoneCalled; }
    public void setBaritoneCalled(boolean val) { this.baritoneCalled = val; }

    public boolean isShulkerRestocking() { return isShulkerRestocking; }
    public void setShulkerRestocking(boolean val) { this.isShulkerRestocking = val; }

    public boolean isItemRestocking() { return isItemRestocking; }
    public void setItemRestocking(boolean val) { this.isItemRestocking = val; }

    public boolean isPostRestocking() { return isPostRestocking; }
    public void setPostRestocking(boolean val) { this.isPostRestocking = val; }

    public boolean isWasEchestFarmerActive() { return wasEchestFarmerActive; }
    public void setWasEchestFarmerActive(boolean val) { this.wasEchestFarmerActive = val; }

    public boolean isProcessingEchestFarmer() { return isProcessingEchestFarmer; }
    public void setProcessingEchestFarmer(boolean val) { this.isProcessingEchestFarmer = val; }

    public RestockType getRestockingType() { return restockingType; }
    public void setRestockingType(RestockType type) { this.restockingType = type; }

    public BlockPos getRestockingStartPosition() { return restockingStartPosition; }
    public void setRestockingStartPosition(BlockPos pos) { this.restockingStartPosition = pos; }

    public BlockPos getFluidPos() { return fluidPos; }
    public void setFluidPos(BlockPos pos) { this.fluidPos = pos; }

    public BlockPos getLastPlayerPos() { return lastPlayerPos; }
    public void setLastPlayerPos(BlockPos pos) { this.lastPlayerPos = pos; }

    public BlockPos getReturnPos() { return returnPos; }
    public void setReturnPos(BlockPos pos) { this.returnPos = pos; }

    public int getTickCounter() { return tickCounter; }
    public void setTickCounter(int val) { this.tickCounter = val; }
    public void incrementTickCounter() { this.tickCounter++; }


    public int getNonSilkPickaxeCount() { return nonSilkPickaxeCount; }
    public void setNonSilkPickaxeCount(int val) { this.nonSilkPickaxeCount = val; }

    public int getPickaxeCount() { return pickaxeCount; }
    public void setPickaxeCount(int val) { this.pickaxeCount = val; }

    public int getObsidianPlaced() { return obsidianPlaced; }
    public void setObsidianPlaced(int val) { this.obsidianPlaced = val; }
    public void incrementObsidianPlaced() { this.obsidianPlaced++; }

    public int getObsidianMined() { return obsidianMined; }
    public void setObsidianMined(int val) { this.obsidianMined = val; }
    public void incrementObsidianMined() { this.obsidianMined++; }

    public int getBlocksMined() { return blocksMined; }
    public void setBlocksMined(int val) { this.blocksMined = val; }
    public void incrementBlocksMined() { this.blocksMined++; }

    public int getNetherrackMined() { return netherrackMined; }
    public void setNetherrackMined(int val) { this.netherrackMined = val; }
    public void incrementNetherrackMined() { this.netherrackMined++; }

    public int getEchestsBroken() { return echestsBroken; }
    public void setEchestsBroken(int val) { this.echestsBroken = val; }
    public void incrementEchestsBroken() { this.echestsBroken++; }

    public int getLifetimeObsidianPlaced() { return lifetimeObsidianPlaced; }
    public void setLifetimeObsidianPlaced(int val) { this.lifetimeObsidianPlaced = val; }

    public int getLifetimeObsidianMined() { return lifetimeObsidianMined; }
    public void setLifetimeObsidianMined(int val) { this.lifetimeObsidianMined = val; }

    public int getLifetimeBlocksMined() { return lifetimeBlocksMined; }
    public void setLifetimeBlocksMined(int val) { this.lifetimeBlocksMined = val; }

    public int getLifetimeEchestsMined() { return lifetimeEchestsMined; }
    public void setLifetimeEchestsMined(int val) { this.lifetimeEchestsMined = val; }

    public int getLifetimeNetherrackMined() { return lifetimeNetherrackMined; }
    public void setLifetimeNetherrackMined(int val) { this.lifetimeNetherrackMined = val; }

    public List<BlockPos> getRemainingBlocksToBreak() { return remainingBlocksToBreak; }
    public List<BlockPos> getPlacementAttempts() { return placementAttempts; }
    public List<BlockPos> getBlockPlaceTimeouts() { return blockPlaceTimeouts; }
    public List<BlockPos> getBrokenBlocks() { return brokenBlocks; }
    public Map<BlockPos, Integer> getRecentPlacementAttempts() { return recentPlacementAttempts; }

    public HighwayDetector.DetectedHighway getDetectedHighway() { return detectedHighway; }
    public void setDetectedHighway(HighwayDetector.DetectedHighway h) { this.detectedHighway = h; }

    /**
     * Resets all state to initial values
     */
    public void reset() {
        playerDirection = null;
        playerCenterPos = null;
        playerStartX = 0;
        playerStartZ = 0;
        playerX = null;
        playerY = null;
        playerZ = null;
        alignmentX = null;
        alignmentZ = null;

        hasSwitchedToFirstSlot = false;
        isLowOnMaterials = false;
        needsToStop = false;
        isPlacingBlocks = false;
        foundMissingBlock = false;
        isSpleefing = false;
        baritoneCalled = false;

        isShulkerRestocking = false;
        isItemRestocking = false;
        isPostRestocking = false;
        wasEchestFarmerActive = false;
        isProcessingEchestFarmer = false;
        restockingType = null;
        restockingStartPosition = null;

        fluidPos = null;
        lastPlayerPos = null;
        returnPos = null;

        tickCounter = 0;
        nonSilkPickaxeCount = 0;
        pickaxeCount = 0;

        obsidianPlaced = 0;
        obsidianMined = 0;
        blocksMined = 0;
        netherrackMined = 0;
        echestsBroken = 0;

        remainingBlocksToBreak.clear();
        placementAttempts.clear();
        blockPlaceTimeouts.clear();
        brokenBlocks.clear();
        recentPlacementAttempts.clear();

        detectedHighway = null;
    }
}
