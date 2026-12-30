// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils;

import musheor.compat.VersionHelper;
import musheor.modules.automation.HighwayBuilder.BuildMode;
import musheor.modules.automation.HighwayBuilder.HighwayType;
import musheor.utils.internal.HighwayDetector;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PathingHelper;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import musheor.utils.internal.PlacementEngine;
import net.minecraft.block.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.util.math.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

import static meteordevelopment.meteorclient.utils.player.ChatUtils.error;
import static meteordevelopment.meteorclient.utils.player.PlayerUtils.isWithin;
import static meteordevelopment.meteorclient.utils.world.BlockUtils.canPlaceBlock;
import static meteordevelopment.meteorclient.utils.world.BlockUtils.getPlaceSide;
import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.modules.automation.KekNuker.*;
import static musheor.utils.BlockPositions.*;
import static musheor.utils.internal.RateController.canInteract;
import static musheor.utils.manager.InventoryManager.switchToItem;
import static musheor.utils.PlayerUtils.*;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.system.MusheorSystem.debug;

public class WorldUtils {
    private static final Minecraft mc = Minecraft.getInstance();

    public record Vec2d(double x, double z) {
        public double distanceTo(Vec2d other) {
            double dx = this.x - other.x;
            double dz = this.z - other.z;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    public static boolean isStandingOnBlock(Block block) {
        if (mc.player == null || mc.level == null) return false;

        BlockPos posBelow = mc.player.blockPosition().below();
        return mc.level.getBlockState(posBelow).getBlock() == block;
    }

    public static BlockPos getOffsetPosition(Direction8 dir) {
        int x = mc.player.getBlockX();
        int y = mc.player.getBlockY();
        int z = mc.player.getBlockZ();
        int dx = 0;
        int dz = 0;

        switch (dir) {
            case NORTH -> dz =  2; case SOUTH -> dz = -2; case EAST  -> dx = -2; case WEST  -> dx =  2;
            case NORTH_EAST -> { dx = -2; dz =  2; } case NORTH_WEST -> { dx =  2; dz =  2; }
            case SOUTH_EAST -> { dx = -2; dz = -2; } case SOUTH_WEST -> { dx =  2; dz = -2; }
            default -> {}
        }
        return new BlockPos(x + dx, y, z + dz);
    }

    public static boolean isOnHighway() {
        if (mc.player == null || mc.level == null) return false;

        HighwayDetector.DetectedHighway detected = resolveDetectedHighway();
        if (detected != null) {
            // Standard highway: on it when within the pavement footprint (perpendicular lane width).
            return HighwayDetector.isWithinPavementFootprint(mc.player.blockPosition(), detected);
        }

        // Custom / undetected highway: fall back to physically standing on obsidian pavement.
        int py = HighwayState.get().getPlayerY() != null ? HighwayState.get().getPlayerY() : mc.player.getBlockY();
        BlockPos below = new BlockPos(mc.player.getBlockX(), py - 1, mc.player.getBlockZ());
        return mc.level.getBlockState(below).getBlock() == Blocks.OBSIDIAN;
    }

    /**
     * Resolves the highway the player is on: the cached auto-mode detection if present,
     * otherwise a fresh detection at the player's position and travel direction. Returns
     * null when no standard highway is within threshold (e.g. Semi-mode custom highways).
     */
    public static HighwayDetector.DetectedHighway resolveDetectedHighway() {
        if (mc.player == null) return null;
        HighwayState state = HighwayState.get();
        HighwayDetector.DetectedHighway detected = state.getDetectedHighway();
        if (detected != null) return detected;

        Direction8 dir = (state.getPlayerDirection() != null) ? state.getPlayerDirection() : getDirection();
        if (dir == null) return null;
        int py = (state.getPlayerY() != null) ? state.getPlayerY() : mc.player.getBlockY();
        return HighwayDetector.detect(mc.player.getBlockX(), mc.player.getBlockZ(), py, dir);
    }

    /**
     * Closest point on the resolved highway's lane at the player's current along-axis position,
     * correcting only the perpendicular offset so forward progress is preserved. Falls back to
     * the stored alignment line (Semi / custom highways) when no standard highway is detected.
     * Returns null if nothing can be resolved.
     */
    public static BlockPos nearestHighwayLanePoint() {
        HighwayDetector.DetectedHighway detected = resolveDetectedHighway();
        if (detected != null) return nearestHighwayLanePoint(detected);

        if (mc.player == null) return null;
        HighwayState state = HighwayState.get();
        Direction8 dir = (state.getPlayerDirection() != null) ? state.getPlayerDirection() : getDirection();
        if (dir == null) return null;
        int ay = (state.getPlayerY() != null) ? state.getPlayerY() : mc.player.getBlockY();

        if (dir == Direction8.EAST || dir == Direction8.WEST) {
            if (state.getAlignmentZ() == null) return null;
            return new BlockPos(mc.player.getBlockX(), ay, (int) Math.floor(state.getAlignmentZ()));
        }
        if (dir == Direction8.NORTH || dir == Direction8.SOUTH) {
            if (state.getAlignmentX() == null) return null;
            return new BlockPos((int) Math.floor(state.getAlignmentX()), ay, mc.player.getBlockZ());
        }
        return null; // diagonal alignment is handled by alignPlayerOnDiagonal()
    }

    /** Nearest on-lane block for a specific detected highway (see {@link #nearestHighwayLanePoint()}). */
    public static BlockPos nearestHighwayLanePoint(HighwayDetector.DetectedHighway detected) {
        if (mc.player == null || detected == null) return null;
        int ay = (HighwayState.get().getPlayerY() != null) ? HighwayState.get().getPlayerY() : mc.player.getBlockY();
        int px = mc.player.getBlockX();
        int pz = mc.player.getBlockZ();

        boolean cardinal = detected.direction == Direction8.NORTH || detected.direction == Direction8.SOUTH
                        || detected.direction == Direction8.EAST  || detected.direction == Direction8.WEST;
        if (cardinal) {
            boolean travelX = detected.direction == Direction8.EAST || detected.direction == Direction8.WEST;
            int axis = (int) detected.axisValue; // perpendicular lane axis (block index)
            // travelX (E/W): correct Z to the axis, keep X (forward). N/S: correct X, keep Z.
            return travelX ? new BlockPos(px, ay, axis) : new BlockPos(axis, ay, pz);
        }

        // Diagonal: nearest point on the invariant line x+z=K (NE-SW) or x-z=K (NW-SE).
        boolean isNESW = detected.direction == Direction8.NORTH_EAST || detected.direction == Direction8.SOUTH_WEST;
        int K = (int) detected.axisValue;
        int tx, tz;
        if (isNESW) {
            tx = (int) Math.round((px - pz + K) / 2.0);
            tz = K - tx;
        } else {
            tx = (int) Math.round((px + pz + K) / 2.0);
            tz = tx - K;
        }
        return new BlockPos(tx, ay, tz);
    }

    public static void pathToHighway() {
        if (mc.player == null || mc.level == null) return;

        // Prefer the resolved highway: path to the nearest point on its lane so only the
        // perpendicular offset is corrected and forward progress is preserved.
        HighwayDetector.DetectedHighway detected = resolveDetectedHighway();
        if (detected != null) {
            BlockPos lane = nearestHighwayLanePoint(detected);
            if (lane != null) {
                if (!mc.player.blockPosition().equals(lane)) {
                    PathingHelper.pathTo(lane);
                    debug("Returning to the %s lane...", detected.label);
                }
                return;
            }
        }

        // Fallback (Semi / custom highway): walk to the nearest obsidian pavement column.
        BlockPos playerPos = mc.player.blockPosition();
        int py = HighwayState.get().getPlayerY() != null ? HighwayState.get().getPlayerY() : playerPos.getY();
        BlockPos nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        int range = 20;
        for (int x = -range; x <= range; x++) {
            for (int z = -range; z <= range; z++) {
                BlockPos pos = new BlockPos(playerPos.getX() + x, py, playerPos.getZ() + z);
                if (mc.level.getBlockState(pos.below()).getBlock() == Blocks.OBSIDIAN) {
                    double distSq = pos.distSqr(playerPos);
                    if (distSq < nearestDistSq) {
                        nearestDistSq = distSq;
                        nearest = pos;
                    }
                }
            }
        }
        if (nearest != null) {
            PathingHelper.pathTo(nearest);
            debug("Going back onto the highway...");
        }
    }

    public static boolean isLiquidTouching(BlockPos pos) {
        return Arrays.stream(Direction.values())
            .filter(dir -> dir != Direction.DOWN)
            .anyMatch(dir -> mc.level.getBlockState(pos.relative(dir)).liquid());
    }

    public static void handleLavaBlockages() {
        if (mc.player == null || mc.level == null) return;
        if (HighwayState.get().getFluidPos() != null) {
            if (mc.level.getFluidState(HighwayState.get().getFluidPos()).getType() != Fluids.LAVA) {
                PathingHelper.cancel();
                HighwayState.get().setFluidPos(null);
            } else {
                PathingHelper.pathTo(HighwayState.get().getFluidPos().atY(HighwayState.get().getPlayerY()));
            }
            return;
        }

        if (HighwayState.get().getLastPlayerPos() != null) {
            if (mc.player.blockPosition().equals(HighwayState.get().getLastPlayerPos())) {
                PathingHelper.cancel();
                HighwayState.get().setLastPlayerPos(null);
            } else {
                PathingHelper.pathTo(HighwayState.get().getLastPlayerPos());
            }
            return;
        }

        if (getHighwayType() == HighwayType.Cardinal) {
            for (BlockPos pos : getCardinalBlocksAhead()) {
                if (PathingHelper.isPathing()) return;
                if (mc.level.getFluidState(pos).getType() == Fluids.FLOWING_LAVA) continue;
                if (mc.level.getFluidState(pos).getType() == Fluids.LAVA) {
                    debug("Found obstructing lava ahead, removing...");
                    toggleAutoWalk(false);
                    HighwayState.get().setFluidPos(pos);
                    HighwayState.get().setLastPlayerPos(mc.player.blockPosition().immutable());
                    return;
                }
            }
        }

        if (getHighwayType() == HighwayType.Diagonal) {
            for (BlockPos pos : getDiagonalBlocksAhead()) {
                if (PathingHelper.isPathing()) return;
                if (mc.level.getFluidState(pos).getType() == Fluids.FLOWING_LAVA) continue;
                if (mc.level.getFluidState(pos).getType() == Fluids.LAVA) {
                    debug("Found obstructing lava ahead, removing...");
                    toggleAutoWalk(false);
                    HighwayState.get().setFluidPos(pos);
                    HighwayState.get().setLastPlayerPos(mc.player.blockPosition().immutable());
                    return;
                }
            }
        }
    }

    public static List<BlockPos> getBlocksEntityIsStandingOn(Entity entity) {
        assert mc.level != null;
        List<BlockPos> blocks = new ArrayList<>();

        AABB box = entity.getBoundingBox();
        // The block layer just beneath the entity's feet — the one actually supporting it.
        int y = (int) Math.floor(box.minY - 0.35);
        int minX = (int) Math.floor(box.minX);
        int maxX = (int) Math.floor(box.maxX);
        int minZ = (int) Math.floor(box.minZ);
        int maxZ = (int) Math.floor(box.maxZ);

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                pos.set(x, y, z);
                BlockState state = mc.level.getBlockState(pos);
                // Skip air and anything the entity can't actually stand on (grass, water, ...) so
                // spleefing only targets blocks that are really holding it up.
                if (state.isAir() || state.getCollisionShape(mc.level, pos).isEmpty()) continue;
                blocks.add(pos.immutable());
            }
        }
        return blocks;
    }

    public static Entity getEntitiesAtBlockPos(Level world, BlockPos pos) {
        AABB box = new AABB(pos);
        List<Entity> entities = world.getEntitiesOfClass(Entity.class, box, e -> true);
        return entities.isEmpty() ? null : entities.getFirst();
    }

    public static boolean airPlace(BlockPos pos, Direction direction) {
        if (mc.player == null || mc.getConnection() == null || mc.gameMode == null) return false;

        predictiveSwapItemWithOffhand();
        sendSequencedBlockHit(InteractionHand.OFF_HAND, getHitResult(pos, direction));
        predictiveSwapItemWithOffhand();

        return true;
    }

    public static BlockHitResult getHitResult(BlockPos pos, Direction direction) {
        return new BlockHitResult(Vec3.atCenterOf(pos), direction, pos, false);
    }

    public static void sendSequencedBlockHit(InteractionHand hand, BlockHitResult hit) {
        mc.gameMode.startPrediction(mc.level, (sequence) ->
            new ServerboundUseItemOnPacket(hand, hit, sequence));
    }

    public static void predictiveSwapItemWithOffhand() {
        //if(isPutBack) isPutBack = false; // Sometimes causes issues??
        if(mc.player == null || mc.level == null) return;
        mc.gameMode.startPrediction(mc.level, (sequence) -> new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
        ItemStack mainHandStack = mc.player.getMainHandItem();
        ItemStack offHandStack = mc.player.getOffhandItem();
        mc.player.getInventory().setItem(mc.player.getInventory().selected, offHandStack);
        mc.player.getInventory().setItem(Inventory.SLOT_OFFHAND, mainHandStack);
    }

    public static boolean airPlace(Item item, BlockPos pos, Direction direction) {
        if (!canPlaceBlock(pos, true, Block.byItem(item))) return false;

        boolean silent = Manager.silentPlace.get();
        switchToItem(item, silent);

        boolean placed = airPlace(pos, direction);
        if (silent) InvUtils.swapBack();

        return placed;
    }

    public static void lookAtBlock(BlockPos blockPos) {
        Vec3 hitPos = Vec3.atCenterOf(blockPos);

        Direction side = getPlaceSide(blockPos);

        if (side != null) {
            blockPos.relative(side);
            hitPos = hitPos.add(Vec3.atLowerCornerOf(side.getUnitVec3i()).scale(0.5));
        }

        assert mc.player != null;

        float[] rotation = getNeededRotations(mc.player, hitPos);
        mc.player.setYRot(rotation[0]);
        mc.player.setXRot(rotation[1]);
    }

    public static void lookAtBlockSideCenter(BlockPos pos, Direction side) {
        Vec3 center = Vec3.atCenterOf(pos);

        float[] rotation = getNeededRotations(mc.player, center.add(Vec3.atLowerCornerOf(side.getUnitVec3i()).scale(0.5)));
        mc.player.setYRot(rotation[0]);
        mc.player.setXRot(rotation[1]);
    }

    static float[] getNeededRotations(LocalPlayer player, Vec3 vec) {
        Vec3 eyesPos = player.getEyePosition();

        double diffX = vec.x - eyesPos.x;
        double diffY = vec.y - eyesPos.y;
        double diffZ = vec.z - eyesPos.z;

        double r = Math.sqrt(diffX * diffX + diffY * diffY + diffZ * diffZ);
        double yaw = -Math.atan2(diffX, diffZ) / Math.PI * 180;

        double pitch = -Math.asin(diffY / r) / Math.PI * 180;

        return new float[]{(float) yaw, (float) pitch};
    }

    public static boolean checkItemsOnGround(List<BlockPos> locations) {
        if (locations.isEmpty()) return false;

        assert mc.player != null;
        for (BlockPos pos : locations) {
            boolean hasGroundBelow = false;

            for (int x = -1; x <= 1 && !hasGroundBelow; x++) {
                for (int z = -1; z <= 1 && !hasGroundBelow; z++) {
                    BlockPos checkPos = pos.offset(x, -1, z);
                    if (!mc.level.getBlockState(checkPos).isAir()) {
                        hasGroundBelow = true;
                    }
                }
            }

            if (!hasGroundBelow) return false;
        }

        return true;
    }

    public static boolean cannotPlaceOrBreak(BlockPos pos, Block block) {
        assert mc.level != null;
        return !mc.level.getBlockState(pos).isAir()
            && (!mc.level.getBlockState(pos).canBeReplaced()
            || mc.level.getBlockState(pos).getBlock() instanceof VineBlock
            || mc.level.getBlockState(pos).getBlock() instanceof SnowLayerBlock)
            && mc.level.getBlockState(pos).getBlock() != block;
    }

    public static void spleefEntities(BlockPos[] positions) {
        // Our own placement targets — never spleef (break) one of these out from under an entity.
        Set<BlockPos> placementTargets = new HashSet<>(Arrays.asList(positions));
        for (BlockPos currentPos : positions) {
            // this hits when an entity is blocking our placement position
            if (BlockUtils.canPlace(currentPos, false) && !BlockUtils.canPlace(currentPos, true)) {
                // entity validation check before continuing
                if (distanceBetweenPlayerAndEndOfPavement(getPavementBlock()) < 1.4) toggleAutoWalk(false);
                Entity entity = getEntitiesAtBlockPos(mc.level, currentPos);
                if (entity == null) continue;
                if (entity == mc.player) continue;
                if (!entity.isAlive() || entity instanceof EndCrystal || entity instanceof Boat) continue;

                List<BlockPos> blocksToBreak = getBlocksEntityIsStandingOn(entity);
                if (blocksToBreak.isEmpty()) continue;

                for (BlockPos spleefPos : blocksToBreak) {
                    // Skip any block that is one of our placement positions (value equality, not ==).
                    if (placementTargets.contains(spleefPos)) continue;
                    nukerPositions.add(spleefPos);
                    nukerPositions.add(spleefPos.below());
                    nukerPositions.add(spleefPos.below().below());
                    //HighwayState.get().setSpleefing(true);
                    debug("Spleefing %s at x: %s y: %s z: %s", entity.getName().getString(), entity.blockPosition().getX(), entity.blockPosition().getY(), entity.blockPosition().getZ());
                }
            }
        }
    }

    public static boolean inRange(BlockPos pos) {
        return mc.player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) <= Manager.placementRange.get() * Manager.placementRange.get();
    }

    public static boolean inRangeOf(BlockPos pos, double range) {
        return mc.player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) <= range * range;
    }

    public static void cleanupRecentPlacements(int currentTick, Block block) {
        HighwayState.get().getRecentPlacementAttempts().entrySet().removeIf(entry ->
            currentTick - entry.getValue() > Manager.placementTimeout.get()
        );
    }

    public static void handleBlockPlacing(BlockPos[] positions, boolean scaffold) {
        HighwayState state = HighwayState.get();
        if (mc.player == null || mc.level == null || state.isSpleefing() || isAttacking()) return;

        boolean diagonal = switch (getPlayerInitialDirection()) {
            case NORTH, EAST, SOUTH, WEST -> false;
            default -> true;
        };

        double distance =  distanceBetweenPlayerAndEndOfPavement(getPavementBlock());
        debug("Distance %s", Math.round(distance * 100) / 100.0);

        if (diagonal) {
            if (distance <= 2 || isPlacingBehindOrBeside()) {
                toggleAutoWalk(false);
                state.setNeedsToStop(true);
            } else {
                state.setNeedsToStop(false);
                toggleAutoWalk(true);
            }
        } else {
            if (distance <= 1.5 || isPlacingBehindOrBeside()) {
                toggleAutoWalk(false);
                state.setNeedsToStop(true);
            } else {
                state.setNeedsToStop(false);
                toggleAutoWalk(true);
            }
        }

        // check breaking after distance check + isPlacingBehindOrBeside to stop it from walking off by itself
        if (getIsBreaking()) return;
        PlacementEngine.placeBlocks(positions, scaffold ? getScaffoldBlock() : getPavementBlock(), Direction.UP, state.getPlacementType());
    }

    public static boolean isPlacingBehindOrBeside() {
        Direction8 dir = getPlayerInitialDirection();
        if (dir == null) return false;

        boolean leftRail = getPlaceLeftRails();
        boolean rightRail = getPlaceRightRails();
        boolean cardinal = dir == Direction8.NORTH || dir == Direction8.SOUTH
            || dir == Direction8.EAST || dir == Direction8.WEST;

        // Positions at and behind the player (f=0 forward, b=2 behind), no front blocks
        BlockPos[] zone = cardinal
            ? getCardinalPositions(0, 1, leftRail, rightRail)
            : getDiagonalPositions(0, 1, leftRail, rightRail);

        if (getPaveCeiling()) {
            BlockPos[] ceiling = cardinal
                ? getCardinalCeilingPositions(0, 1, leftRail, rightRail)
                : getDiagonalCeilingPositions(0, 1, leftRail, rightRail);

            BlockPos[] combined = new BlockPos[zone.length + ceiling.length];
            System.arraycopy(zone, 0, combined, 0, zone.length);
            System.arraycopy(ceiling, 0, combined, zone.length, ceiling.length);
            zone = combined;
        }

        HighwayState state = HighwayState.get();
        HighwayDetector.DetectedHighway detected = state.getDetectedHighway();
        // Rail Y level: the level where rails sit (one above the floor).
        // getPlayerY() may be null in Semi mode — use MIN_VALUE so the Y check never matches.
        int railY = state.getPlayerY() != null ? state.getPlayerY() : Integer.MIN_VALUE;

        for (BlockPos pos : zone) {
            // Rail slots suppressed at intersections must stay clear — they will never
            // be placed, so stopping for them would deadlock the player indefinitely.
            if (detected != null && pos.getY() == railY && HighwayDetector.isRailSuppressed(pos, detected)) continue;
            if (BlockUtils.canPlace(pos, true)) return true;
        }
        return false;
    }

    public static void placeBlocksFromList(List<BlockPos> list, Block block) {
        boolean silent = Manager.silentPlace.get();
        switchToItem(block.asItem(), silent);
        predictiveSwapItemWithOffhand();
        for (BlockPos currentPos : list) {
            if (BlockUtils.canPlace(currentPos, true) && isWithin(currentPos, 4.5)) {
                if (canInteract())
                    sendSequencedBlockHit(InteractionHand.OFF_HAND, getHitResult(currentPos, Direction.DOWN));
                else break;
            }
        }
        predictiveSwapItemWithOffhand();
        if (silent) InvUtils.swapBack();
    }

    public static void handleSimpleScaffolding() {
        if (mc.player == null || mc.level == null) return;
        BlockPos playerPos = mc.player.blockPosition();
        for (int offset = 1; offset <= 4; offset++) {
            BlockPos targetPos = switch (getPlayerInitialDirection()) {
                case NORTH -> playerPos.offset(0, -1, -offset);
                case SOUTH -> playerPos.offset(0, -1, offset);
                case EAST -> playerPos.offset(offset, -1, 0);
                case WEST -> playerPos.offset(-offset, -1, 0);
                case NORTH_EAST -> playerPos.offset(+offset, -1, -offset);
                case NORTH_WEST -> playerPos.offset(-offset, -1, -offset);
                case SOUTH_EAST -> playerPos.offset(+offset, -1, +offset);
                case SOUTH_WEST -> playerPos.offset(-offset, -1, +offset);
            };

            if (targetPos == null) return;
            if (mc.getConnection() == null) return;

            if (mc.level.getBlockState(targetPos).getBlock() == Blocks.SOUL_SAND) {
                BlockUtils.breakBlock(targetPos, false);
            }
            if (mc.level.getBlockState(targetPos).isAir()) {
                airPlace(Items.NETHERRACK, targetPos, Direction.DOWN);
            }
        }
    }

    public static double distanceBetweenPlayerAndEndOfPavement(Block block) {
        int offsetX = 0, offsetZ = 0;
        Direction8 direction = getPlayerInitialDirection();

        switch (direction) {
            case NORTH -> offsetZ = -1;
            case SOUTH -> offsetZ =  1;
            case EAST  -> offsetX =  1;
            case WEST  -> offsetX = -1;
            case NORTH_EAST ->  { offsetX =  1; offsetZ = -1; }
            case SOUTH_WEST ->  { offsetX = -1; offsetZ =  1; }
            case NORTH_WEST ->  { offsetX = -1; offsetZ = -1; }
            case SOUTH_EAST ->  { offsetX =  1; offsetZ =  1; }
        }

        assert mc.player != null;
        assert mc.level != null;
        Vec3 playerPos = VersionHelper.get().getPlayerPos();
        Vec3 blockPos = null;

        for (int i = 0; i <= 5; i++) {
            double pX = VersionHelper.get().getPlayerPos().x() + offsetX * i;
            double pZ = VersionHelper.get().getPlayerPos().z() + offsetZ * i;
            BlockPos centerPos = BlockPos.containing(new Vec3(pX, playerPos.y() - 1, pZ));

            if (block == Blocks.OBSIDIAN) {
                if (mc.level.getBlockState(centerPos).getBlock() != Blocks.OBSIDIAN
                && mc.level.getBlockState(centerPos).getBlock() != Blocks.CRYING_OBSIDIAN) {
                    blockPos = Vec3.atCenterOf(centerPos);
                    break;
                }
            } else {
                if (!mc.level.getBlockState(centerPos).getBlock().defaultBlockState().isSolid()) {
                    blockPos = Vec3.atCenterOf(centerPos);
                    break;
                }
            }
        }

        if (blockPos == null) return 10;

        return getEuclideanDistance(blockPos, playerPos);
    }

    public static Block getBlockState(BlockPos pos) {
        assert mc.level != null && mc.player != null;
        return mc.level.getBlockState(pos).getBlock();
    }

    public static void sendRebreakBlockPacket(BlockPos pos, Direction face) {
        // STOP: finish breaking immediately
        Objects.requireNonNull(mc.getConnection()).send(
            new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                pos,
                face
            )
        );
    }

    public static double getEuclideanDistance(BlockPos bP, BlockPos pP) {
        double dx, dz;
        if (bP.getX() > pP.getX()) dx = bP.getX() - pP.getX();
        else dx = pP.getX() - bP.getX();
        if (bP.getZ() > pP.getZ()) dz = bP.getZ() - pP.getZ();
        else dz = pP.getZ() - bP.getZ();

        return Math.sqrt(dx * dx + dz * dz);
    }

    public static double getEuclideanDistance(Vec3 pos1, Vec3 pos2) {
        double dx, dz;
        if (pos1.x() > pos2.x()) dx = pos1.x() - pos2.x();
        else dx = pos2.x() - pos1.x();
        if (pos1.z() > pos2.z()) dz = pos1.z() - pos2.z();
        else dz = pos2.z() - pos1.z();

        return Math.sqrt(dx * dx + dz * dz);
    }

    public static void stopPlayerFromColliding() {
        assert mc.player != null && mc.level != null;
        int offset = 1, offsetX = 0, offsetZ = 0;
        boolean isDiagonal = false;
        Direction8 direction = getPlayerInitialDirection();

        switch(direction) {
            case NORTH_EAST ->  { offsetX = offset;  offsetZ = -offset; isDiagonal = true; }
            case SOUTH_WEST ->  { offsetX = -offset; offsetZ = offset;  isDiagonal = true; }
            case NORTH_WEST ->  { offsetX = -offset; offsetZ = -offset;  isDiagonal = true; }
            case SOUTH_EAST ->  { offsetX =  offset; offsetZ =  offset; isDiagonal = true; }
            case NORTH -> offsetZ = -offset;
            case EAST  -> offsetX =  offset;
            case SOUTH -> offsetZ =  offset;
            case WEST  -> offsetX = -offset;
        }

        // For diagonal movement the player body also clips into the two cardinal-component blocks
        // adjacent to the diagonal forward block, so we must check all three positions.
        int[][] checks = isDiagonal
            ? new int[][]{{offsetX, offsetZ}, {offsetX, 0}, {0, offsetZ}}
            : new int[][]{{offsetX, offsetZ}};

        int height = 0;
        if (getHighwayMode() == BuildMode.Pave) height = 3;
        if (getHighwayMode() == BuildMode.Tunnel) height = 4;

        for (int[] check : checks) {
            for (int i = 0; i < height; i++) {
                BlockPos checkPos = mc.player.blockPosition().offset(check[0], i, check[1]);
                if (!mc.level.getBlockState(checkPos).getCollisionShape(mc.level, checkPos).isEmpty()) {
                    toggleAutoWalk(false);
                    debug("Collision detected in front of the player");
                }
            }
        }
    }

    public static boolean stopPlayerFromFalling() {
        assert mc.player != null && mc.level != null;
        int offsetX = 0, offsetZ = 0;
        Direction8 direction = getPlayerInitialDirection();

        switch(direction) {
            case NORTH_EAST ->  { offsetX =  1; offsetZ = -1; }
            case SOUTH_WEST ->  { offsetX = -1; offsetZ =  1; }
            case NORTH_WEST ->  { offsetX = -1; offsetZ = -1; }
            case SOUTH_EAST ->  { offsetX =  1; offsetZ =  1; }
        }

        if(mc.level.getBlockState(mc.player.blockPosition().offset(offsetX, -1, offsetZ)).isAir()) {
            BlockPos position = mc.player.blockPosition().offset(offsetX, -1, offsetZ);
            boolean silent = Manager.silentPlace.get();
            switchToItem(Items.NETHERRACK, silent);
            airPlace(position, Direction.DOWN);
            if (silent) InvUtils.swapBack();
            return true;
        }
        return false;
    }

    public static boolean findItemOnGround(Item targetItem) {
        if (mc.level == null || mc.player == null) return false;
        int SEARCH_RADIUS = 10;
        int MAX_Y = 122;

        AABB searchArea = new AABB(
            mc.player.getX() - SEARCH_RADIUS,
            mc.player.getY() - SEARCH_RADIUS,
            mc.player.getZ() - SEARCH_RADIUS,
            mc.player.getX() + SEARCH_RADIUS,
            MAX_Y,
            mc.player.getZ() + SEARCH_RADIUS
        );

        List<ItemEntity> items = mc.level.getEntitiesOfClass(ItemEntity.class, searchArea,
            itemEntity -> itemEntity.getItem().getItem() == targetItem);

        return !items.isEmpty();
    }

    public static void findAndPickupItem(Item item) {
        if (mc.player == null || mc.level == null) return;

        ItemEntity nearestItemEntity = null;
        double closestDistanceSq = Double.MAX_VALUE;

        // Search for item entities in world
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ItemEntity)) continue;

            ItemEntity itemEntity = (ItemEntity) entity;
            if (itemEntity.getItem().getItem() != item) continue;

            double distSq = entity.distanceToSqr(mc.player);
            if (distSq < closestDistanceSq) {
                closestDistanceSq = distSq;
                nearestItemEntity = itemEntity;
            }
        }

        // If we found a matching item
        if (nearestItemEntity != null) {
            BlockPos targetPos = nearestItemEntity.blockPosition();
            PathingHelper.goToItem(targetPos);
        } else {
            error("No matching item found nearby.");
        }
    }

    public static Direction getFacingDirection(float yaw, float pitch) {
        // Check vertical first
        if (pitch > 60) return Direction.DOWN;
        if (pitch < -60) return Direction.UP;

        // Otherwise horizontal
        yaw = yaw % 360;
        if (yaw < 0) yaw += 360;

        if (yaw >= 315 || yaw < 45) return Direction.SOUTH;
        if (yaw >= 45 && yaw < 135) return Direction.WEST;
        if (yaw >= 135 && yaw < 225) return Direction.NORTH;
        return Direction.EAST;
    }

    public static Direction8 getDirection() {
        assert mc.player != null;
        return Direction8.fromYaw(mc.player.getYRot());
    }

    public enum Direction8 {
        SOUTH,
        SOUTH_WEST,
        WEST,
        NORTH_WEST,
        NORTH,
        NORTH_EAST,
        EAST,
        SOUTH_EAST;

        public static Direction8 fromYaw(float yaw) {
            // Normalize 0-> 360
            float normalized = (yaw % 360 + 360) % 360;

            // Index
            int i = Math.round(normalized / 45f) % 8;

            return Direction8.values()[i];
        }

        public Direction8 getOpposite() {
            return Direction8.values()[(this.ordinal() + 4) % 8];
        }

        public static float getOppositeYaw(float currentYaw) {
            float normalized = (currentYaw % 360 + 360) % 360;
            return (normalized + 180) % 360;
        }

        public static float getYawFromD8(Direction8 direction) {
            return direction.ordinal() * 45f; // 8 directions → each 45°
        }
    }
}
