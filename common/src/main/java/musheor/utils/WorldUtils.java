// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils;

import musheor.compat.VersionHelper;
import musheor.utils.internal.HighwayDetector;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PathingHelper;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import musheor.utils.internal.PlacementEngine;
import net.minecraft.block.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;
import net.minecraft.world.World;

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
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    public record Vec2d(double x, double z) {
        public double distanceTo(Vec2d other) {
            double dx = this.x - other.x;
            double dz = this.z - other.z;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    public static boolean isStandingOnBlock(Block block) {
        if (mc.player == null || mc.world == null) return false;

        BlockPos posBelow = mc.player.getBlockPos().down();
        return mc.world.getBlockState(posBelow).getBlock() == block;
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
        if (mc.player == null || mc.world == null) return false;

        HighwayDetector.DetectedHighway detected = resolveDetectedHighway();
        if (detected != null) {
            // Standard highway: on it when within the pavement footprint (perpendicular lane width).
            return HighwayDetector.isWithinPavementFootprint(mc.player.getBlockPos(), detected);
        }

        // Custom / undetected highway: fall back to physically standing on obsidian pavement.
        int py = HighwayState.get().getPlayerY() != null ? HighwayState.get().getPlayerY() : mc.player.getBlockY();
        BlockPos below = new BlockPos(mc.player.getBlockX(), py - 1, mc.player.getBlockZ());
        return mc.world.getBlockState(below).getBlock() == Blocks.OBSIDIAN;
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
        if (mc.player == null || mc.world == null) return;

        // Prefer the resolved highway: path to the nearest point on its lane so only the
        // perpendicular offset is corrected and forward progress is preserved.
        HighwayDetector.DetectedHighway detected = resolveDetectedHighway();
        if (detected != null) {
            BlockPos lane = nearestHighwayLanePoint(detected);
            if (lane != null) {
                if (!mc.player.getBlockPos().equals(lane)) {
                    PathingHelper.pathTo(lane);
                    debug("Returning to the %s lane...", detected.label);
                }
                return;
            }
        }

        // Fallback (Semi / custom highway): walk to the nearest obsidian pavement column.
        BlockPos playerPos = mc.player.getBlockPos();
        int py = HighwayState.get().getPlayerY() != null ? HighwayState.get().getPlayerY() : playerPos.getY();
        BlockPos nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        int range = 20;
        for (int x = -range; x <= range; x++) {
            for (int z = -range; z <= range; z++) {
                BlockPos pos = new BlockPos(playerPos.getX() + x, py, playerPos.getZ() + z);
                if (mc.world.getBlockState(pos.down()).getBlock() == Blocks.OBSIDIAN) {
                    double distSq = pos.getSquaredDistance(playerPos);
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
            .anyMatch(dir -> mc.world.getBlockState(pos.offset(dir)).isLiquid());
    }

    public static void handleLavaBlockages() {
        if (mc.player == null || mc.world == null) return;
        if (HighwayState.get().getFluidPos() != null) {
            if (mc.world.getFluidState(HighwayState.get().getFluidPos()).getFluid() != Fluids.LAVA) {
                PathingHelper.cancel();
                HighwayState.get().setFluidPos(null);
            } else {
                PathingHelper.pathTo(HighwayState.get().getFluidPos().withY(HighwayState.get().getPlayerY()));
            }
            return;
        }

        if (HighwayState.get().getLastPlayerPos() != null) {
            if (mc.player.getBlockPos().equals(HighwayState.get().getLastPlayerPos())) {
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
                if (mc.world.getFluidState(pos).getFluid() == Fluids.FLOWING_LAVA) continue;
                if (mc.world.getFluidState(pos).getFluid() == Fluids.LAVA) {
                    debug("Found obstructing lava ahead, removing...");
                    toggleAutoWalk(false);
                    HighwayState.get().setFluidPos(pos);
                    HighwayState.get().setLastPlayerPos(mc.player.getBlockPos().toImmutable());
                    return;
                }
            }
        }

        if (getHighwayType() == HighwayType.Diagonal) {
            for (BlockPos pos : getDiagonalBlocksAhead()) {
                if (PathingHelper.isPathing()) return;
                if (mc.world.getFluidState(pos).getFluid() == Fluids.FLOWING_LAVA) continue;
                if (mc.world.getFluidState(pos).getFluid() == Fluids.LAVA) {
                    debug("Found obstructing lava ahead, removing...");
                    toggleAutoWalk(false);
                    HighwayState.get().setFluidPos(pos);
                    HighwayState.get().setLastPlayerPos(mc.player.getBlockPos().toImmutable());
                    return;
                }
            }
        }
    }

    public static List<BlockPos> getBlocksEntityIsStandingOn(Entity entity) {
        assert mc.world != null;
        List<BlockPos> blocks = new ArrayList<>();

        Box box = entity.getBoundingBox();
        // The block layer just beneath the entity's feet — the one actually supporting it.
        int y = (int) Math.floor(box.minY - 0.35);
        int minX = (int) Math.floor(box.minX);
        int maxX = (int) Math.floor(box.maxX);
        int minZ = (int) Math.floor(box.minZ);
        int maxZ = (int) Math.floor(box.maxZ);

        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                pos.set(x, y, z);
                BlockState state = mc.world.getBlockState(pos);
                // Skip air and anything the entity can't actually stand on (grass, water, ...) so
                // spleefing only targets blocks that are really holding it up.
                if (state.isAir() || state.getCollisionShape(mc.world, pos).isEmpty()) continue;
                blocks.add(pos.toImmutable());
            }
        }
        return blocks;
    }

    public static Entity getEntitiesAtBlockPos(World world, BlockPos pos) {
        Box box = new Box(pos);
        List<Entity> entities = world.getEntitiesByClass(Entity.class, box, e -> true);
        return entities.isEmpty() ? null : entities.getFirst();
    }

    public static boolean airPlace(BlockPos pos, Direction direction) {
        if (mc.player == null || mc.getNetworkHandler() == null || mc.interactionManager == null) return false;

        predictiveSwapItemWithOffhand();
        sendSequencedBlockHit(Hand.OFF_HAND, getHitResult(pos, direction));
        predictiveSwapItemWithOffhand();

        return true;
    }

    public static BlockHitResult getHitResult(BlockPos pos, Direction direction) {
        return new BlockHitResult(Vec3d.ofCenter(pos), direction, pos, false);
    }

    public static void sendSequencedBlockHit(Hand hand, BlockHitResult hit) {
        mc.interactionManager.sendSequencedPacket(mc.world, (sequence) ->
            new PlayerInteractBlockC2SPacket(hand, hit, sequence));
    }

    public static void predictiveSwapItemWithOffhand() {
        //if(isPutBack) isPutBack = false; // Sometimes causes issues??
        if(mc.player == null || mc.world == null) return;
        mc.interactionManager.sendSequencedPacket(mc.world, (sequence) -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));
        ItemStack mainHandStack = mc.player.getMainHandStack();
        ItemStack offHandStack = mc.player.getOffHandStack();
        mc.player.getInventory().setStack(mc.player.getInventory().selectedSlot, offHandStack);
        mc.player.getInventory().setStack(PlayerInventory.OFF_HAND_SLOT, mainHandStack);
    }

    public static boolean airPlace(Item item, BlockPos pos, Direction direction) {
        if (!canPlaceBlock(pos, true, Block.getBlockFromItem(item))) return false;

        boolean silent = Manager.silentPlace.get();
        switchToItem(item, silent);

        boolean placed = airPlace(pos, direction);
        if (silent) InvUtils.swapBack();

        return placed;
    }

    public static void lookAtBlock(BlockPos blockPos) {
        Vec3d hitPos = Vec3d.ofCenter(blockPos);

        Direction side = getPlaceSide(blockPos);

        if (side != null) {
            blockPos.offset(side);
            hitPos = hitPos.add(Vec3d.of(side.getVector()).multiply(0.5));
        }

        assert mc.player != null;

        float[] rotation = getNeededRotations(mc.player, hitPos);
        mc.player.setYaw(rotation[0]);
        mc.player.setPitch(rotation[1]);
    }

    public static void lookAtBlockSideCenter(BlockPos pos, Direction side) {
        Vec3d center = Vec3d.ofCenter(pos);

        float[] rotation = getNeededRotations(mc.player, center.add(Vec3d.of(side.getVector()).multiply(0.5)));
        mc.player.setYaw(rotation[0]);
        mc.player.setPitch(rotation[1]);
    }

    static float[] getNeededRotations(ClientPlayerEntity player, Vec3d vec) {
        Vec3d eyesPos = player.getEyePos();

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
                    BlockPos checkPos = pos.add(x, -1, z);
                    if (!mc.world.getBlockState(checkPos).isAir()) {
                        hasGroundBelow = true;
                    }
                }
            }

            if (!hasGroundBelow) return false;
        }

        return true;
    }

    public static boolean cannotPlaceOrBreak(BlockPos pos, Block block) {
        assert mc.world != null;
        return !mc.world.getBlockState(pos).isAir()
            && (!mc.world.getBlockState(pos).isReplaceable()
            || mc.world.getBlockState(pos).getBlock() instanceof VineBlock
            || mc.world.getBlockState(pos).getBlock() instanceof SnowBlock)
            && mc.world.getBlockState(pos).getBlock() != block;
    }

    public static void spleefEntities(BlockPos[] positions) {
        // Our own placement targets — never spleef (break) one of these out from under an entity.
        Set<BlockPos> placementTargets = new HashSet<>(Arrays.asList(positions));
        for (BlockPos currentPos : positions) {
            // this hits when an entity is blocking our placement position
            if (BlockUtils.canPlace(currentPos, false) && !BlockUtils.canPlace(currentPos, true)) {
                // entity validation check before continuing
                if (distanceBetweenPlayerAndEndOfPavement(getPavementBlock()) < 1.4) toggleAutoWalk(false);
                Entity entity = getEntitiesAtBlockPos(mc.world, currentPos);
                if (entity == null) continue;
                if (entity == mc.player) continue;
                if (!entity.isAlive() || entity instanceof EndCrystalEntity || entity instanceof BoatEntity) continue;

                List<BlockPos> blocksToBreak = getBlocksEntityIsStandingOn(entity);
                if (blocksToBreak.isEmpty()) continue;

                for (BlockPos spleefPos : blocksToBreak) {
                    // Skip any block that is one of our placement positions (value equality, not ==).
                    if (placementTargets.contains(spleefPos)) continue;
                    nukerPositions.add(spleefPos);
                    nukerPositions.add(spleefPos.down());
                    nukerPositions.add(spleefPos.down().down());
                    //HighwayState.get().setSpleefing(true);
                    debug("Spleefing %s at x: %s y: %s z: %s", entity.getName().getString(), entity.getBlockPos().getX(), entity.getBlockPos().getY(), entity.getBlockPos().getZ());
                }
            }
        }
    }

    public static boolean inRange(BlockPos pos) {
        return mc.player.squaredDistanceTo(pos.getX(), pos.getY(), pos.getZ()) <= Manager.placementRange.get() * Manager.placementRange.get();
    }

    public static boolean inRangeOf(BlockPos pos, double range) {
        return mc.player.squaredDistanceTo(pos.getX(), pos.getY(), pos.getZ()) <= range * range;
    }

    public static void cleanupRecentPlacements(int currentTick, Block block) {
        HighwayState.get().getRecentPlacementAttempts().entrySet().removeIf(entry ->
            currentTick - entry.getValue() > Manager.placementTimeout.get()
        );
    }

    public static void handleBlockPlacing(BlockPos[] positions, boolean scaffold) {
        HighwayState state = HighwayState.get();
        if (mc.player == null || mc.world == null || state.isSpleefing() || isAttacking()) return;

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
                    sendSequencedBlockHit(Hand.OFF_HAND, getHitResult(currentPos, Direction.DOWN));
                else break;
            }
        }
        predictiveSwapItemWithOffhand();
        if (silent) InvUtils.swapBack();
    }

    public static void handleSimpleScaffolding() {
        if (mc.player == null || mc.world == null) return;
        BlockPos playerPos = mc.player.getBlockPos();
        for (int offset = 1; offset <= 4; offset++) {
            BlockPos targetPos = switch (getPlayerInitialDirection()) {
                case NORTH -> playerPos.add(0, -1, -offset);
                case SOUTH -> playerPos.add(0, -1, offset);
                case EAST -> playerPos.add(offset, -1, 0);
                case WEST -> playerPos.add(-offset, -1, 0);
                case NORTH_EAST -> playerPos.add(+offset, -1, -offset);
                case NORTH_WEST -> playerPos.add(-offset, -1, -offset);
                case SOUTH_EAST -> playerPos.add(+offset, -1, +offset);
                case SOUTH_WEST -> playerPos.add(-offset, -1, +offset);
            };

            if (targetPos == null) return;
            if (mc.getNetworkHandler() == null) return;

            if (mc.world.getBlockState(targetPos).getBlock() == Blocks.SOUL_SAND) {
                BlockUtils.breakBlock(targetPos, false);
            }
            if (mc.world.getBlockState(targetPos).isAir()) {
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
        assert mc.world != null;
        Vec3d playerPos = VersionHelper.get().getPlayerPos();
        Vec3d blockPos = null;

        for (int i = 0; i <= 5; i++) {
            double pX = VersionHelper.get().getPlayerPos().getX() + offsetX * i;
            double pZ = VersionHelper.get().getPlayerPos().getZ() + offsetZ * i;
            BlockPos centerPos = BlockPos.ofFloored(new Vec3d(pX, playerPos.getY() - 1, pZ));

            if (block == Blocks.OBSIDIAN) {
                if (mc.world.getBlockState(centerPos).getBlock() != Blocks.OBSIDIAN
                && mc.world.getBlockState(centerPos).getBlock() != Blocks.CRYING_OBSIDIAN) {
                    blockPos = Vec3d.ofCenter(centerPos);
                    break;
                }
            } else {
                if (!mc.world.getBlockState(centerPos).getBlock().getDefaultState().isSolid()) {
                    blockPos = Vec3d.ofCenter(centerPos);
                    break;
                }
            }
        }

        if (blockPos == null) return 10;

        return getEuclideanDistance(blockPos, playerPos);
    }

    public static Block getBlockState(BlockPos pos) {
        assert mc.world != null && mc.player != null;
        return mc.world.getBlockState(pos).getBlock();
    }

    public static void sendRebreakBlockPacket(BlockPos pos, Direction face) {
        // STOP: finish breaking immediately
        Objects.requireNonNull(mc.getNetworkHandler()).sendPacket(
            new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK,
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

    public static double getEuclideanDistance(Vec3d pos1, Vec3d pos2) {
        double dx, dz;
        if (pos1.getX() > pos2.getX()) dx = pos1.getX() - pos2.getX();
        else dx = pos2.getX() - pos1.getX();
        if (pos1.getZ() > pos2.getZ()) dz = pos1.getZ() - pos2.getZ();
        else dz = pos2.getZ() - pos1.getZ();

        return Math.sqrt(dx * dx + dz * dz);
    }

    public static void stopPlayerFromColliding() {
        assert mc.player != null && mc.world != null;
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
                BlockPos checkPos = mc.player.getBlockPos().add(check[0], i, check[1]);
                if (!mc.world.getBlockState(checkPos).getCollisionShape(mc.world, checkPos).isEmpty()) {
                    toggleAutoWalk(false);
                    debug("Collision detected in front of the player");
                }
            }
        }
    }

    public static boolean stopPlayerFromFalling() {
        assert mc.player != null && mc.world != null;
        int offsetX = 0, offsetZ = 0;
        Direction8 direction = getPlayerInitialDirection();

        switch(direction) {
            case NORTH_EAST ->  { offsetX =  1; offsetZ = -1; }
            case SOUTH_WEST ->  { offsetX = -1; offsetZ =  1; }
            case NORTH_WEST ->  { offsetX = -1; offsetZ = -1; }
            case SOUTH_EAST ->  { offsetX =  1; offsetZ =  1; }
        }

        if(mc.world.getBlockState(mc.player.getBlockPos().add(offsetX, -1, offsetZ)).isAir()) {
            BlockPos position = mc.player.getBlockPos().add(offsetX, -1, offsetZ);
            boolean silent = Manager.silentPlace.get();
            switchToItem(Items.NETHERRACK, silent);
            airPlace(position, Direction.DOWN);
            if (silent) InvUtils.swapBack();
            return true;
        }
        return false;
    }

    public static boolean findItemOnGround(Item targetItem) {
        if (mc.world == null || mc.player == null) return false;
        int SEARCH_RADIUS = 10;
        int MAX_Y = 122;

        Box searchArea = new Box(
            mc.player.getX() - SEARCH_RADIUS,
            mc.player.getY() - SEARCH_RADIUS,
            mc.player.getZ() - SEARCH_RADIUS,
            mc.player.getX() + SEARCH_RADIUS,
            MAX_Y,
            mc.player.getZ() + SEARCH_RADIUS
        );

        List<ItemEntity> items = mc.world.getEntitiesByClass(ItemEntity.class, searchArea,
            itemEntity -> itemEntity.getStack().getItem() == targetItem);

        return !items.isEmpty();
    }

    public static void findAndPickupItem(Item item) {
        if (mc.player == null || mc.world == null) return;

        ItemEntity nearestItemEntity = null;
        double closestDistanceSq = Double.MAX_VALUE;

        // Search for item entities in world
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof ItemEntity)) continue;

            ItemEntity itemEntity = (ItemEntity) entity;
            if (itemEntity.getStack().getItem() != item) continue;

            double distSq = entity.squaredDistanceTo(mc.player);
            if (distSq < closestDistanceSq) {
                closestDistanceSq = distSq;
                nearestItemEntity = itemEntity;
            }
        }

        // If we found a matching item
        if (nearestItemEntity != null) {
            BlockPos targetPos = nearestItemEntity.getBlockPos();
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
        return Direction8.fromYaw(mc.player.getYaw());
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
