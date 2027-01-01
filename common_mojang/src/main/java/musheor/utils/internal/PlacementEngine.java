// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.internal;

import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import musheor.utils.manager.RotationManager;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.List;

import static meteordevelopment.meteorclient.utils.world.BlockUtils.getPlaceSide;
import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.system.MusheorSystem.PlacementType.AirPlaceSwap;
import static musheor.utils.system.MusheorSystem.debug;
import musheor.utils.WorldUtils.Direction8;

/**
 * Internal placement engine for block operations.
 * Handles the core placement algorithm and packet management.
 */
public class PlacementEngine {
    private static final Minecraft mc = Minecraft.getInstance();

    private PlacementEngine() {}

    /**
     * Attempts to place blocks at the given positions, let {@code HighwayState} handle the placement type and
     * @return number of blocks successfully queued for placement
     */
    public static int placeBlocks(BlockPos[] positions, Block block, Direction side, MusheorSystem.PlacementType type) {
        if (mc.player == null || mc.level == null) return 0;

        HighwayState state =  HighwayState.get();
        int placed = 0;
        boolean canPlace = false;

        // Check if any position needs a block
        for (BlockPos pos : positions) {
            if (mc.level.getBlockState(pos).getBlock() != block
                && BlockUtils.canPlace(pos, true)
                && isInRange(pos)
                && !state.getRecentPlacementAttempts().containsKey(pos)) {
                canPlace = true;
                break;
            }
        }

        if (!canPlace) return 0;

        boolean silent = Manager.silentPlace.get();
        switchToItem(block.asItem(), silent);

        switch (type) {
            case Airplace, AirPlaceSwap -> {
                if (type == AirPlaceSwap) swapOffhand();
                for (BlockPos pos : positions) {
                    if (!BlockUtils.canPlace(pos, true)) continue;
                    if (!isInRange(pos)) continue;
                    if (!RateController.canInteract()) break;

                    // Skip if recently attempted
                    if (state.getRecentPlacementAttempts().containsKey(pos)) continue;

                    state.setPlacingBlocks(true);
                    sendPlacementPacket(type == AirPlaceSwap ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, createHitResult(pos, side));
                    state.getRecentPlacementAttempts().put(pos, state.getTickCounter());
                    if (block == Blocks.OBSIDIAN) state.incrementObsidianPlaced();
                    placed++;

                    logPlacement(block, pos);
                }
                if (type == AirPlaceSwap) swapOffhand();
            }
            case Rotate -> {
                for (BlockPos pos : positions) {
                    Direction placeSide = getPlaceSide(pos);
                    if (placeSide == null) continue;
                    if (!BlockUtils.canPlace(pos, true)) continue;
                    if (!isInRange(pos)) continue;
                    if (!RateController.canInteract()) break;

                    state.setPlacingBlocks(true);
                    BlockUtils.place(pos, InteractionHand.MAIN_HAND, mc.player.getInventory().selected, true, 0, false, true, false);
                    logPlacement(block, pos);
                    placed++;
                    break;
                }
            }
        }
        if (silent) InvUtils.swapBack();
        state.setPlacingBlocks(false);
        return placed;
    }

    /**
     * Places blocks from a list with rate limiting
     */
    public static int placeBlocksFromList(List<BlockPos> positions, Block block, boolean rotate, boolean requireSwap) {
        if (mc.player == null || mc.level == null) return 0;
        int placed = 0;
        boolean silent = Manager.silentPlace.get();
        switchToItem(block.asItem(), silent);

        if (rotate) {
            for (BlockPos pos : positions) {
                if (!BlockUtils.canPlace(pos, true)) continue;
                if (!isInRange(pos)) continue;
                if (!RateController.canInteract()) break;

                BlockUtils.place(pos, InteractionHand.MAIN_HAND, mc.player.getInventory().selected, true, 0, false, true, false);
                logPlacement(block, pos);
                placed++;
                break;
            }
        } else {

            if (requireSwap) swapOffhand();
            for (BlockPos pos : positions) {
                if (!BlockUtils.canPlace(pos, true)) continue;
                if (!isInExtendedRange(pos, 4.5)) continue;
                if (!RateController.canInteract()) break;

                sendPlacementPacket(InteractionHand.OFF_HAND, createHitResult(pos, Direction.DOWN));
                logPlacement(block, pos);
                placed++;
            }
            if (requireSwap) swapOffhand();
        }
        if (silent) InvUtils.swapBack();
        return placed;
    }

    // ---------------------------------------------------------------------------
    // Aimed batch placement.
    //
    // The entry points above aim at the block centre, which is all a plain building block needs but
    // throws orientation away: stairs, slabs, hoppers, chests, logs and friends derive their placed
    // state from the hit face, the hit's y-fraction and the player's own facing. A caller that cares
    // about orientation (the Printer simulates it up front through Block#getPlacedState) resolves the
    // BlockHitResult itself and hands it over finished — so all this side owns is the mechanics every
    // placement shares: getting the item into the hand (silently when silent-place is on), the offhand
    // dance for AirPlaceSwap, the look-at rotation for Rotate, and undoing all of it afterwards.
    // ---------------------------------------------------------------------------

    /**
     * An open placement batch: the block is in the main hand — silently, when silent-place is on — and,
     * for {@code AirPlaceSwap}, parked in the offhand, for as many placements as the caller sends this
     * tick. It MUST be closed (use try-with-resources), or the offhand swap and the silent slot restore
     * are left dangling and the player is visibly holding the wrong item.
     */
    public static final class Batch implements AutoCloseable {
        private final Block block;
        private final MusheorSystem.PlacementType type;
        private final boolean silent;
        private final boolean ready;
        private final int slot;   // hotbar slot the item ended up in; -1 if it never made it there
        private boolean offhand;  // item is currently parked in the offhand (AirPlaceSwap)
        private boolean closed;
        private boolean spent;    // a rotation-place was queued: nothing more may be sent this tick
        private int placed;

        private Batch(Block block, MusheorSystem.PlacementType type, boolean silent, boolean ready, int slot) {
            this.block = block;
            this.type = type;
            this.silent = silent;
            this.ready = ready;
            this.slot = slot;
        }

        /**
         * False when the item is not usable this tick — the swap was visible (and still has to settle
         * server-side) or the item had to be pulled out of the main inventory first. Callers should back
         * off for a tick instead of placing; see {@code InventoryManager#prepareForPlacement}.
         */
        public boolean ready() { return ready; }

        /** How many placements actually went out through this batch. */
        public int placed() { return placed; }

        /** The hand placements are sent from — the offhand only while AirPlaceSwap has the item parked there. */
        public InteractionHand hand() { return offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND; }

        /** Places at {@code hit} without ever rotating; see {@link #place(BlockPos, BlockHitResult, boolean)}. */
        public boolean place(BlockPos pos, BlockHitResult hit) {
            return place(pos, hit, false);
        }

        /**
         * Sends one placement at the caller's own hit result, so whatever orientation that hit encodes is
         * preserved exactly.
         *
         * @param allowRotate may we turn the player to look at the hit before clicking? Pass true ONLY when
         *                    the placed state cannot depend on where the player is facing. For an
         *                    orientation-sensitive block the caller's facing is load-bearing (it is half of
         *                    what decides the block's facing) and has already been applied, so turning to
         *                    look at the hit would place the block the wrong way round. Ignored unless the
         *                    placement type is {@code Rotate}.
         *
         * @return whether the placement was sent. False means nothing went out — the batch isn't usable, or
         *         it already spent its one rotation-place for this tick — so a caller looping over positions
         *         should stop and NOT book the position as attempted.
         */
        public boolean place(BlockPos pos, BlockHitResult hit, boolean allowRotate) {
            if (!ready || closed || spent || mc.player == null || mc.level == null || mc.gameMode == null) return false;

            // Never hand the tick to meteor's Rotations while a module owns our rotation. Rotations aims at
            // the hit vector, which is an arbitrary angled yaw/pitch, and it spoofs only the PACKET — the
            // client keeps predicting with the published rotation while the server is told we face the aim.
            // That is a rotation/movement mismatch of exactly the kind Grim sets us back for, so in that
            // case we send the plain interact and let the published rotation stand.
            if (type == MusheorSystem.PlacementType.Rotate && allowRotate && slot >= 0
                    && !RotationManager.isActive()) {
                // The rotation callback runs later in the same tick (SendMovementPackets.Post), by which
                // time this batch is closed and the hand is restored — so the swap has to live INSIDE the
                // callback, exactly the way meteor's BlockUtils#place does it.
                Vec3 target = hit.getLocation();
                Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target), () -> {
                    InvUtils.swap(slot, silent);
                    BlockUtils.interact(hit, InteractionHand.MAIN_HAND, true);
                    if (silent) InvUtils.swapBack();
                });
                // Meteor only runs the callback of the FIRST rotation queued in a tick — the rest are drained
                // as bare look packets — so a second rotation-place this tick would be booked as attempted
                // without ever being sent. One per tick, like the engine's other Rotate paths.
                spent = true;
            } else {
                sendPlacementPacket(hand(), hit);
            }

            placed++;
            logPlacement(block, pos);
            return true;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (offhand) {
                swapOffhand();
                offhand = false;
            }
            if (silent) InvUtils.swapBack();
        }
    }

    /**
     * Opens a {@link Batch} for {@code block}. A null {@code type} falls back to the configured placement
     * type — {@code HighwayState} only learns it when the setting is touched, so it can legitimately be
     * null on a fresh launch.
     */
    public static Batch beginBatch(Block block, MusheorSystem.PlacementType type) {
        if (type == null) type = Manager.placementType.get();
        if (mc.player == null || mc.level == null || mc.gameMode == null)
            return new Batch(block, type, false, false, -1);

        Item item = block.asItem();
        boolean silent = Manager.silentPlace.get();
        boolean ready = prepareForPlacement(item);
        // Resolved AFTER the swap: prepareForPlacement may have pulled the item out of the inventory.
        Batch batch = new Batch(block, type, silent, ready, getHotbarSlotWithItem(item));

        if (ready && type == AirPlaceSwap) {
            swapOffhand();
            batch.offhand = true;
        }
        return batch;
    }

    /** One-off aimed placement — same rules as {@link Batch#place}, for callers with a single position. */
    public static boolean placeAimed(BlockPos pos, BlockHitResult hit, Block block,
                                     MusheorSystem.PlacementType type, boolean allowRotate) {
        try (Batch batch = beginBatch(block, type)) {
            return batch.place(pos, hit, allowRotate);
        }
    }

    public static void placeSingleBlock(BlockPos pos, Direction direction, MusheorSystem.PlacementType type, boolean silent) {
        if (mc.player == null || mc.level == null) return;
        switch (type) {
            case Airplace -> airPlace(pos, direction, false, silent);
            case AirPlaceSwap -> airPlace(pos, direction, true, silent);
            case Rotate -> rotatePlace(pos);
        }
    }

    /**
     * Performs a single air placement
     */
    public static boolean airPlace(BlockPos pos, Direction direction, boolean requireSwap, boolean silent) {
        return airPlace(pos, direction, Block.byItem(mc.player.getMainHandItem().getItem()), requireSwap, silent);
    }

    public static boolean airPlace(BlockPos pos, Direction direction, Block block, boolean requireSwap, boolean silent) {
        if (mc.player == null || mc.getConnection() == null || mc.gameMode == null) {
            return false;
        }

        InvUtils.swap(getHotbarSlotWithItem(block.asItem()), silent);
        if (requireSwap) swapOffhand();
        sendPlacementPacket(requireSwap ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, createHitResult(pos, direction));
        if (requireSwap) swapOffhand();
        if (silent) InvUtils.swapBack();

        return true;
    }

    public static boolean rotatePlace(BlockPos pos) {
        if (mc.player == null || mc.getConnection() == null || mc.gameMode == null) {
            return false;
        }

        Direction side = getPlaceSide(pos);
        if (side == null) return false;

        return BlockUtils.place(pos, InteractionHand.MAIN_HAND, mc.player.getInventory().selected, true, 0, false, true, false);
    }

    /**
     * Calculates distance to end of pavement
     */
    public static double distanceToEndOfPavement(Block block, int playerY) {
        if (mc.player == null || mc.level == null) return 10;

        int[] offset = getDirectionalOffset(getPlayerInitialDirection());
        BlockPos playerPos = mc.player.blockPosition().atY(playerY - 1);

        for (int i = 0; i <= 8; i++) {
            int blockX = mc.player.getBlockX() + offset[0] * i;
            int blockZ = mc.player.getBlockZ() + offset[1] * i;
            BlockPos checkPos = new BlockPos(blockX, playerY - 1, blockZ);

            if (mc.level.getBlockState(checkPos).getBlock() != block) {
                return calculateDistance(checkPos, playerPos);
            }
        }

        return 10;
    }

    private static void sendPlacementPacket(InteractionHand hand, BlockHitResult hit) {
        mc.gameMode.startPrediction(mc.level, (sequence) ->
            new ServerboundUseItemOnPacket(hand, hit, sequence));
    }

    private static BlockHitResult createHitResult(BlockPos pos, Direction direction) {
        return new BlockHitResult(Vec3.atCenterOf(pos), direction, pos, false);
    }

    private static void swapOffhand() {
        if (mc.player == null) return;
        mc.player.connection.send(new ServerboundPlayerActionPacket(
            ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
            BlockPos.ZERO,
            Direction.DOWN
        ));

        var mainHand = mc.player.getMainHandItem();
        var offHand = mc.player.getOffhandItem();
        mc.player.getInventory().setItem(mc.player.getInventory().selected, offHand);
        mc.player.getInventory().setItem(Inventory.SLOT_OFFHAND, mainHand);
    }

    private static boolean isInRange(BlockPos pos) {
        if (mc.player == null) return false;
        double rangeSq = Manager.placementRange.get();
        return mc.player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) <= rangeSq * rangeSq;
    }

    private static boolean isInExtendedRange(BlockPos pos, double range) {
        if (mc.player == null) return false;
        return mc.player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) <= range * range;
    }

    private static int[] getDirectionalOffset(Direction8 direction) {
        return switch (direction) {
            case NORTH -> new int[]{0, -1};
            case SOUTH -> new int[]{0, 1};
            case EAST -> new int[]{1, 0};
            case WEST -> new int[]{-1, 0};
            case NORTH_EAST -> new int[]{1, -1};
            case SOUTH_WEST -> new int[]{-1, 1};
            case NORTH_WEST -> new int[]{-1, -1};
            case SOUTH_EAST -> new int[]{1, 1};
        };
    }

    private static double calculateDistance(BlockPos a, BlockPos b) {
        double dx = Math.abs(a.getX() - b.getX());
        double dz = Math.abs(a.getZ() - b.getZ());
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static void logPlacement(Block block, BlockPos pos) {
        if (HWB != null && Manager.enableChatDebugging.get()) {
            debug("placed §5%s §rat %s, %s, %s",
                BuiltInRegistries.ITEM.getKey(block.asItem()).toString(),
                pos.getX(), pos.getY(), pos.getZ());
        }
    }
}
