// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.internal.PathingHelper;
import musheor.utils.system.MusheorSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractChestBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static musheor.modules.automation.HighwayBuilder.getIsEchestFarming;
import static musheor.utils.manager.InventoryManager.countEmptySlots;
import static musheor.utils.PlayerUtils.*;
import static musheor.utils.WorldUtils.isOnHighway;
import static musheor.utils.WorldUtils.pathToHighway;

public class GatherItem extends Module {
    private static final int RESCAN_INTERVAL = 20;
    /** Ticks to let Baritone pick up a freshly set goal before its idle state means anything. */
    private static final int GOAL_GRACE_TICKS = 5;

    private static final double PLAYER_WIDTH = 0.6;
    private static final double PLAYER_HEIGHT = 1.8;
    /** Vanilla collects items inside the player box expanded by (1, 0.5, 1) — shrunk a little for safety. */
    private static final double PICKUP_MARGIN_XZ = 0.8;
    private static final double PICKUP_MARGIN_Y = 0.4;

    /** Full blocks that are solid enough to pass the face check but unsafe / unreliable to stand on. */
    private static final Set<Block> UNSAFE_GROUND = Set.of(
        Blocks.MAGMA_BLOCK, Blocks.SLIME_BLOCK, Blocks.HONEY_BLOCK, Blocks.POWDER_SNOW,
        Blocks.SCAFFOLDING, Blocks.CACTUS, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.NETHER_PORTAL
    );
    /** Blocks with no collision that would still trap or hurt us if we stood in them. */
    private static final Set<Block> UNSAFE_TO_ENTER = Set.of(
        Blocks.COBWEB, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.NETHER_PORTAL, Blocks.END_PORTAL,
        Blocks.POWDER_SNOW, Blocks.SWEET_BERRY_BUSH
    );

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Item> item = sgGeneral.add(new ItemSetting.Builder()
        .name("item")
        .description("Item to gather")
        .defaultValue(Items.OBSIDIAN)
        .build()
    );

    private final Setting<Integer> searchRadius = sgGeneral.add(new IntSetting.Builder()
        .name("search-radius")
        .description("Maximum radius to scan for items")
        .defaultValue(16)
        .sliderRange(1, 128)
        .build()
    );

    private final Setting<Integer> stuckTimeout = sgGeneral.add(new IntSetting.Builder()
        .name("stuck-timeout")
        .description("Seconds to reach a stand position before giving up on it and trying the next one")
        .defaultValue(5)
        .sliderRange(1, 30)
        .build()
    );

    private final Setting<Integer> unreachableCooldown = sgGeneral.add(new IntSetting.Builder()
        .name("unreachable-cooldown")
        .description("Seconds an item is ignored after every position around it failed")
        .defaultValue(10)
        .sliderRange(3, 60)
        .build()
    );

    private final Setting<Boolean> ignoreBelowPavement = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-below-y119")
        .description("Ignores items below Y-level 119 to prevent the paver from digging underground")
        .defaultValue(true)
        .build()
    );

    public GatherItem() {
        super(musheor.AUTOMATION, "pickup-item", "A helper module that finds and picks up nearby items.");
    }

    private ItemEntity currentTarget = null;
    private BlockPos lastItemPos = null;
    /** The single stand position Baritone is currently pathing to. */
    private BlockPos currentGoal = null;
    /** Remaining stand positions for the current item, best first. */
    private final Deque<BlockPos> candidates = new ArrayDeque<>();
    /** Items every position failed for, mapped to the tick their cooldown expires. */
    private final Map<UUID, Integer> unreachable = new HashMap<>();

    private int tick = 0;
    private int ticksSinceRescan = RESCAN_INTERVAL;
    private int goalTicks = 0;
    private boolean skippedUnreachable = false;

    @Override
    public void onActivate() {
        clearTarget();
        unreachable.clear();
        ticksSinceRescan = RESCAN_INTERVAL;
        skippedUnreachable = false;
    }

    @Override
    public void onDeactivate() {
        cancelBaritone();
        clearTarget();
    }

    /** Force a fresh scan on the next tick. Called externally by HighwayBuilder etc. */
    public void findNearbyItem() {
        clearTarget();
        ticksSinceRescan = RESCAN_INTERVAL;
    }

    private void clearTarget() {
        currentTarget = null;
        lastItemPos = null;
        currentGoal = null;
        candidates.clear();
        goalTicks = 0;
    }

    private ItemEntity findNearestItemEntity() {
        if (mc.player == null || mc.level == null) return null;
        int radius = searchRadius.get();
        AABB searchArea = new AABB(
            mc.player.getX() - radius, mc.player.getY() - radius, mc.player.getZ() - radius,
            mc.player.getX() + radius, mc.player.getY() + radius, mc.player.getZ() + radius
        );
        double radiusSq = (double) radius * radius;
        return mc.level.getEntitiesOfClass(ItemEntity.class, searchArea,
                e -> e.getItem().getItem() == item.get()
                    && e.distanceToSqr(mc.player) <= radiusSq
                    && !unreachable.containsKey(e.getUUID())
                    && !(ignoreBelowPavement.get() && e.getBlockY() < 119))
            .stream()
            .min(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)))
            .orElse(null);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        Module echestFarmer = Modules.get().get(EchestFarmer.class);
        Module hwb = Modules.get().get(HighwayBuilder.class);
        if (echestFarmer != null && echestFarmer.isActive() && getIsEchestFarming()) return;

        if (countEmptySlots() == 0) {
            if (!isOnHighway() && hwb.isActive()) {
                toggleAutoWalk(false);
                if (!PathingHelper.isPathing()) {
                    pathToHighway();
                }
            }
            MusheorSystem.debug("Inventory full, toggling off gather item...");
            toggle();
            return;
        }

        tick++;
        unreachable.values().removeIf(expiry -> expiry <= tick);
        ticksSinceRescan++;

        boolean targetGone = currentTarget == null || !currentTarget.isAlive() || currentTarget.isRemoved();

        // Re-scan when the interval elapses or the current target was picked up / despawned
        if (targetGone || ticksSinceRescan >= RESCAN_INTERVAL) {
            ItemEntity found = findNearestItemEntity();
            if (found != currentTarget) {
                clearTarget();
                currentTarget = found;
            }
            ticksSinceRescan = 0;
        }

        if (currentTarget == null) {
            ChatUtils.info(skippedUnreachable
                ? "No reachable " + item.get().getDefaultInstance().getItemName().getString() + " found nearby."
                : "No more " + item.get().getDefaultInstance().getItemName().getString() + " found nearby.");

            if (!isOnHighway() && hwb.isActive()) {
                toggleAutoWalk(false);
                if (!PathingHelper.isPathing()) {
                    pathToHighway();
                }
            }
            toggle();
            return;
        }

        // A drifting item invalidates the positions we picked around its old block.
        BlockPos itemPos = currentTarget.blockPosition();
        if (!itemPos.equals(lastItemPos)) {
            lastItemPos = itemPos;
            candidates.clear();
            candidates.addAll(findStandPositions(currentTarget));
            nextGoal();
        }

        if (currentGoal == null) return; // nextGoal() already gave up on this target

        // The goal can be invalidated while we walk to it — the block under it gets mined, lava
        // flows in, someone places something in it.
        if (!isStandable(currentGoal)) {
            nextGoal("stand position is no longer safe");
            return;
        }

        if (++goalTicks > stuckTimeout.get() * 20) {
            nextGoal("timed out");
            return;
        }

        // Arrived: the item is collected within a tick or two, or the timeout above moves us on.
        // Nothing to do until then.
        if (mc.player.blockPosition().equals(currentGoal) || inPickupRange()) return;

        // Baritone let go of the goal without us arriving — it could not route there.
        if (goalTicks > GOAL_GRACE_TICKS && !PathingHelper.isBusy()) nextGoal("no path to it");
    }

    /** Moves on to the next stand position, or blacklists the item once they are all used up. */
    private void nextGoal(String reason) {
        if (reason != null && currentGoal != null) {
            MusheorSystem.debug("Stand position %s failed (%s), trying the next one...", currentGoal.toShortString(), reason);
        }
        nextGoal();
    }

    private void nextGoal() {
        currentGoal = candidates.poll();
        goalTicks = 0;

        if (currentGoal == null) {
            MusheorSystem.debug("No reachable position around the %s, skipping it...", item.get().getDefaultInstance().getItemName().getString());
            if (currentTarget != null) unreachable.put(currentTarget.getUUID(), tick + unreachableCooldown.get() * 20);
            skippedUnreachable = true;
            cancelBaritone();
            clearTarget();
            ticksSinceRescan = RESCAN_INTERVAL; // rescan immediately next tick
            return;
        }

        PathingHelper.pathTo(currentGoal);
    }

    /**
     * The positions we could collect {@code target} from: its own block and the eight around it, at
     * whichever heights the player both fits and reaches the item from. Nearest to the player first.
     */
    private List<BlockPos> findStandPositions(ItemEntity target) {
        List<BlockPos> positions = new ArrayList<>();
        BlockPos itemPos = target.blockPosition();

        // Feet between two blocks below and one above the item is the whole band an item can be
        // collected from, so there is nothing to gain by looking outside it.
        for (int dy = 1; dy >= -2; dy--) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos stand = new BlockPos(itemPos.getX() + dx, itemPos.getY() + dy, itemPos.getZ() + dz);
                    if (isStandable(stand) && canPickUpFrom(stand, target)) positions.add(stand);
                }
            }
        }

        positions.sort(Comparator.comparingDouble(pos -> target.distanceToSqr(Vec3.atCenterOf(pos))));
        return positions;
    }

    /** True when the target is already inside the pickup box of where the player is actually standing. */
    private boolean inPickupRange() {
        return mc.player.getBoundingBox()
            .inflate(PICKUP_MARGIN_XZ, PICKUP_MARGIN_Y, PICKUP_MARGIN_XZ)
            .intersects(currentTarget.getBoundingBox());
    }

    /** True when an item sitting at {@code target} lands inside the pickup box of a player standing at {@code stand}. */
    private boolean canPickUpFrom(BlockPos stand, ItemEntity target) {
        double cx = stand.getX() + 0.5, cz = stand.getZ() + 0.5, y = stand.getY();
        AABB playerBox = new AABB(
            cx - PLAYER_WIDTH / 2, y, cz - PLAYER_WIDTH / 2,
            cx + PLAYER_WIDTH / 2, y + PLAYER_HEIGHT, cz + PLAYER_WIDTH / 2
        ).inflate(PICKUP_MARGIN_XZ, PICKUP_MARGIN_Y, PICKUP_MARGIN_XZ);

        return playerBox.intersects(target.getBoundingBox());
    }

    /** True when the player can actually occupy {@code pos}: solid ground below it and room for the body. */
    private boolean isStandable(BlockPos pos) {
        if (mc.level == null) return false;
        if (pos.getY() <= mc.level.getMinY()) return false;

        BlockPos groundPos = pos.below();
        BlockState ground = mc.level.getBlockState(groundPos);
        if (ground.isAir()) return false;                                 // nothing to stand on — not mid air
        if (!ground.getFluidState().isEmpty()) return false;
        if (UNSAFE_GROUND.contains(ground.getBlock())) return false;
        if (ground.getBlock() instanceof AbstractChestBlock<?>) return false;
        if (ground.getBlock() instanceof BedBlock) return false;
        // The top face must be a full square: rules out chests, slabs, fences, walls, panes, hoppers,
        // cauldrons and every other partial block Baritone refuses to walk on.
        if (!ground.isFaceSturdy(mc.level, groundPos, Direction.UP)) return false;

        return isFree(pos) && isFree(pos.above());
    }

    /** True when {@code pos} is empty enough for part of the player's body to occupy it. */
    private boolean isFree(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        if (!state.getCollisionShape(mc.level, pos).isEmpty()) return false;
        if (UNSAFE_TO_ENTER.contains(state.getBlock())) return false;

        FluidState fluid = state.getFluidState();
        return fluid.getType() != Fluids.LAVA && fluid.getType() != Fluids.FLOWING_LAVA;
    }
}
