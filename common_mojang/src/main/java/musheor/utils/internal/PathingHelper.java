// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils.internal;

import net.minecraft.world.phys.Vec3;
import musheor.compat.BaritoneHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import java.util.List;

import static musheor.utils.system.MusheorSystem.debug;

/**
 * Internal pathfinding helper for Baritone integration.
 * Centralizes all pathfinding operations for easier management.
 * <p>
 * Baritone is optional: without it every query reports idle and every request is ignored,
 * so callers never have to guard and never touch a Baritone class themselves.
 */
public class PathingHelper {
    private static final Minecraft mc = Minecraft.getInstance();

    private PathingHelper() {}

    /**
     * Whether Baritone is installed, for features that cannot work at all without it.
     */
    public static boolean isAvailable() {
        return BaritoneHelper.isLoaded();
    }

    /**
     * Checks if Baritone is currently pathing
     */
    public static boolean isPathing() {
        return isAvailable() && BaritoneHelper.get().isPathing();
    }

    public static boolean hasGoal() {
        return isAvailable() && BaritoneHelper.get().hasPath();
    }

    /**
     * Whether Baritone still owns movement for a goal that was handed to it.
     * <p>
     * Unlike {@link #isPathing()} this also covers the gap between requesting a path and the executor
     * starting to walk it — the path is calculated on another thread and that can take several ticks,
     * during which {@code isPathing()} is false even though Baritone is very much in charge. Callers
     * that hand control over and wait for it to come back must use this, otherwise they resume driving
     * the player on top of Baritone and neither ever reaches the goal.
     */
    public static boolean isBusy() {
        return isAvailable() && BaritoneHelper.get().isBusy();
    }

    /**
     * Checks if Baritone's elytra process is currently active
     */
    public static boolean isElytraActive() {
        return isAvailable() && BaritoneHelper.get().isElytraActive();
    }

    /**
     * Cancels current Baritone path
     */
    public static void cancel() {
        if (isAvailable()) BaritoneHelper.get().cancel();
    }

    /**
     * Sets a block goal and starts pathing to it
     */
    public static void pathTo(int x, int y, int z) {
        if (isAvailable()) BaritoneHelper.get().pathTo(x, y, z);
    }

    /**
     * Paths to a specific block position
     */
    public static void pathTo(BlockPos pos) {
        pathTo(pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * Paths to within {@code range} blocks of a position
     */
    public static void pathNear(BlockPos pos, int range) {
        if (isAvailable()) BaritoneHelper.get().pathNear(pos.getX(), pos.getY(), pos.getZ(), range);
    }

    /**
     * Paths to XZ coordinates (any Y level)
     */
    public static void pathToXZ(int x, int z) {
        if (isAvailable()) BaritoneHelper.get().pathToXZ(x, z);
    }

    /**
     * Flies to a specific XZ position using Baritone's elytra process.
     * @return true if flying was started, false if already active or Baritone is missing
     */
    public static boolean flyToXZ(int x, int z) {
        return isAvailable() && BaritoneHelper.get().flyToXZ(x, z);
    }

    /**
     * Executes a Baritone command
     */
    public static void executeCommand(String command) {
        if (isAvailable()) BaritoneHelper.get().executeCommand(command);
    }

    /**
     * Every Baritone selection as a {min, max} pair; empty without Baritone or without selections.
     */
    public static List<BlockPos[]> getSelections() {
        return isAvailable() ? BaritoneHelper.get().getSelections() : List.of();
    }

    /**
     * Finds and paths to the nearest obsidian highway
     */
    public static boolean pathToNearestHighway(int playerY, int searchRange) {
        if (mc.player == null || mc.level == null) return false;

        BlockPos playerPos = mc.player.blockPosition();
        BlockPos nearest = null;
        double nearestDistSq = Double.MAX_VALUE;

        for (int x = -searchRange; x <= searchRange; x++) {
            for (int z = -searchRange; z <= searchRange; z++) {
                BlockPos pos = new BlockPos(playerPos.getX() + x, playerY, playerPos.getZ() + z);
                if (mc.level.getBlockState(pos.atY(playerY - 1)).getBlock() == Blocks.OBSIDIAN) {
                    double distSq = Vec3.atCenterOf(playerPos).distanceToSqr(pos.getX(), playerY, pos.getZ());
                    if (distSq <= 5 * 5 && distSq < nearestDistSq) {
                        nearestDistSq = distSq;
                        nearest = pos;
                    }
                }
            }
        }

        if (nearest != null) {
            pathTo(nearest);
            debug("Going back onto the highway...");
            return true;
        }

        return false;
    }

    /**
     * Handles lava blockage detection and pathfinding
     * @return true if lava was found and being handled
     */
    public static boolean handleLavaBlockage(BlockPos checkPos, BlockPos currentPlayerPos, int playerY) {
        if (mc.level == null) return false;

        if (mc.level.getFluidState(checkPos).getType() == Fluids.FLOWING_LAVA) {
            return false; // Flowing lava, ignore
        }

        if (mc.level.getFluidState(checkPos).getType() == Fluids.LAVA) {
            debug("Found obstructing lava ahead, removing...");
            return true;
        }

        return false;
    }

    /**
     * Finds and goes to a dropped item
     */
    public static void goToItem(BlockPos itemPos) {
        executeCommand(String.format("goto %d %d %d", itemPos.getX(), itemPos.getY(), itemPos.getZ()));
    }
}
