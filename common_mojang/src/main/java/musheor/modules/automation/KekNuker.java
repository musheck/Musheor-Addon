// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.LitematicaHelper;
import musheor.modules.features.KekMine;
import musheor.musheor;
import musheor.utils.internal.PathingHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.awt.*;
import java.util.*;
import java.util.List;

import static musheor.modules.automation.HighwayBuilder.getPlayerInitialDirection;
import static musheor.modules.automation.HighwayBuilder.isEating;
import static musheor.modules.features.KekMine.instantKekBlock;
import static musheor.modules.features.KekMine.kekStance;
import static musheor.modules.hud.HudInfoPlus.getLastGlobalRate;

import musheor.utils.WorldUtils.Direction8;
import musheor.utils.internal.HighwayDetector;
import musheor.utils.internal.HighwayState;
import static musheor.utils.BlockPositions.getCardinalNukerPositions;
import static musheor.utils.BlockPositions.getDiagonalNukerPositions;
import static musheor.utils.BlockPositions.getCardinalPositions;
import static musheor.utils.BlockPositions.getDiagonalPositions;
import static musheor.utils.RenderUtils.renderGroupedPositions;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.system.MusheorSystem.Manager;

public class KekNuker extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPathfind = settings.createGroup("Pathfind");
    private final SettingGroup sgRender = settings.createGroup("Render");
    private static final Minecraft mc = Minecraft.getInstance();

    public static KekNuker kekNuker;

    public final Setting<NukerMode> nukerMode = sgGeneral.add(new EnumSetting.Builder<NukerMode>()
        .name("nuker-mode")
        .defaultValue(NukerMode.Normal)
        .build()
    );

    private final Setting<LayerType> layerType = sgGeneral.add(new EnumSetting.Builder<LayerType>()
        .name("layer-type")
        .description("Controls where blocks are allowed to be broken (layer handling)")
        .defaultValue(LayerType.Flatten)
        .visible(() -> nukerMode.get() != NukerMode.Highway)
        .build()
    );

    private final Setting<SortMode> sortMode = sgGeneral.add(new EnumSetting.Builder<SortMode>()
        .name("sort-mode")
        .description("Choose what order to mine the blocks in")
        .defaultValue(SortMode.Efficient)
        .build()
    );

    public final Setting<Shape> shape = sgGeneral.add(new EnumSetting.Builder<Shape>()
        .name("shape")
        .defaultValue(Shape.Sphere)
        .visible(() -> nukerMode.get() != NukerMode.Highway)
        .build()
    );

    public final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range")
        .defaultValue(5.5)
        .min(2)
        .max(8)
        .decimalPlaces(1)
        .build()
    );

    private final Setting<Boolean> belowFeetLast = sgGeneral.add(new BoolSetting.Builder()
        .name("below-feet-last")
        .description("Makes it so the block you are standing on is only mined when all other blocks in range are broken")
        .defaultValue(false)
        .visible(() -> nukerMode.get() != NukerMode.Highway)
        .build()
    );

    private final Setting<Boolean> ignoreAir = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-air")
        .description("Ignores air blocks in the schematic.")
        .visible(() -> LitematicaHelper.isLoaded() && nukerMode.get() == NukerMode.Litematica)
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> avoidSpillingLiquid = sgGeneral.add(new BoolSetting.Builder()
        .name("avoid-spilling-liquids")
        .description("Prevents you from mining blocks that will cause liquid to flow everywhere")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> noPacketKick = sgGeneral.add(new BoolSetting.Builder()
        .name("prevent-packet-kick")
        .description("+100000 aura setting")
        .defaultValue(true)
        .build()
    );

    public final Setting<Integer> bpt = sgGeneral.add(new IntSetting.Builder()
        .name("blocks-per-tick")
        .description("Maximum blocks to try to break per tick. (Only for instant-breakable-blocks)")
        .defaultValue(35)
        .min(1)
        .sliderRange(1, 100)
        .build()
    );

    private final Setting<ListMode> listMode = sgGeneral.add(new EnumSetting.Builder<ListMode>()
        .name("list-mode")
        .description("Selection mode")
        .defaultValue(ListMode.Disabled)
        .build()
    );

    private final Setting<List<Block>> whitelist = sgGeneral.add(new BlockListSetting.Builder()
        .name("whitelist")
        .description("The blocks you want to mine.")
        .defaultValue()
        .visible(() -> listMode.get() == ListMode.Whitelist)
        .build()
    );

    private final Setting<List<Block>> blacklist = sgGeneral.add(new BlockListSetting.Builder()
        .name("blacklist")
        .description("The blocks you don't want to mine.")
        .defaultValue()
        .visible(() -> listMode.get() == ListMode.Blacklist)
        .build()
    );

    private final Setting<Boolean> pathfind = sgPathfind.add(new BoolSetting.Builder()
        .name("auto-pathfind")
        .description("Automatically pathfinds when no blocks are in range")
        .defaultValue(false)
        .visible(() -> nukerMode.get() != NukerMode.Highway)
        .build()
    );

    private final Setting<Integer> pathfindChunkRange = sgPathfind.add(new IntSetting.Builder()
        .name("pathfind-chunk-range")
        .description("Maximum range in chunks the pathfinder can scan for more blocks to break")
        .defaultValue(4)
        .sliderMax(8)
        .visible(() -> nukerMode.get() != NukerMode.Highway)
        .build()
    );

    private final Setting<Integer> chunksPerTick = sgPathfind.add(new IntSetting.Builder()
        .name("chunks-per-tick")
        .description("How many chunks to scan per tick when searching for more blocks. Higher values find targets faster at the cost of CPU per tick.")
        .defaultValue(2)
        .min(1)
        .sliderMax(8)
        .visible(() -> nukerMode.get() != NukerMode.Highway)
        .build()
    );

    private final Setting<Boolean> globalRendering = sgRender.add(new BoolSetting.Builder()
        .name("global-rendering")
        .defaultValue(true)
        .description("Synchronize rendering with Musheor-Tab")
        .build()
    );

    private final Setting<SettingColor> renderColor = sgRender.add(new ColorSetting.Builder()
        .name("color")
        .defaultValue(new SettingColor(Color.cyan))
        .description("Custom color for rendering (lines / wireframe)")
        .visible(() -> !globalRendering.get())
        .build()
    );

    public static List<BlockPos> nukerPositions = new ArrayList<>();
    private static List<BlockPos> blocksToBreak = new ArrayList<>();
    public static final Map<BlockPos, Integer> recentBreakAttempts = new HashMap<>();
    private int currentTick;
    // Chunk-batched scan state
    private int chunkScanRadius = -1;
    private int chunkScanRingIndex = 0;
    private BlockPos chunkScanGoal = null;
    private BlockPos chunkScanRingBest = null;
    private boolean wasBreaking = false;

    public KekNuker() {
        super(musheor.AUTOMATION, "kek-nuker", "Mines blocks in radius of the player");
        kekNuker = this;
    }

    public static boolean getIsBreaking() {
        return (!blocksToBreak.isEmpty() && kekNuker.isActive()) || !kekStance.idle();
    }

    public static List<Block> getBlacklist() {
        return kekNuker.blacklist.get();
    }

    @Override
    public void onActivate() {
        recentBreakAttempts.clear();
        currentTick = 0;
        chunkScanRadius = -1;
        chunkScanRingIndex = 0;
        chunkScanGoal = null;
        chunkScanRingBest = null;
        wasBreaking = false;

        if (nukerMode.get() == NukerMode.BaritoneSelection && !PathingHelper.isAvailable()) {
            error("Baritone is not installed. Install Baritone or switch to another mode.");
            toggle();
        }
    }

    @Override
    public void onDeactivate() {
        nukerPositions.clear();
        blocksToBreak.clear();
        kekStance.queue.clear();
        chunkScanGoal = null;
        chunkScanRingBest = null;
        chunkScanRadius = -1;
        if (pathfind.get() && (PathingHelper.isPathing() || PathingHelper.hasGoal())) PathingHelper.cancel();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        if (isEating()) return;
        currentTick++;

        // Clean up stale break attempts (positions that failed or timed out)
        recentBreakAttempts.entrySet().removeIf(entry -> {
            // If the server confirmed the break, remove from attempts
            if (mc.level.getBlockState(entry.getKey()).isAir()) {
                return true;
            }
            return currentTick - entry.getValue() > kekStance.breakTimeout.get();
        });

        Module kekMine = Modules.get().get(KekMine.class);
        if (nukerMode.get() == NukerMode.Normal) {
            nukerPositions.clear();
            nukerPositions = getRadius(shape.get(), range.get());
        } else if (nukerMode.get() == NukerMode.Litematica) {
            if (!LitematicaHelper.isLoaded()) {
                warning("Litematica is not installed. Install Litematica or switch to another mode.");
                toggle();
                return;
            }
            nukerPositions.clear();
            nukerPositions.addAll(LitematicaHelper.get().getWrongSchematicBlocks(range.get(), ignoreAir.get()));
        } else if (nukerMode.get() == NukerMode.BaritoneSelection) {
            nukerPositions.clear();
            nukerPositions.addAll(getBaritoneSelectionBlocks());
        }

        // Determine blocks to actually break
        blocksToBreak.clear();
        for (BlockPos pos : nukerPositions) {
            BlockState state = mc.level.getBlockState(pos);

            if (nukerMode.get() != NukerMode.Highway) {
                if (layerType.get() == LayerType.Flatten && pos.getY() < mc.player.blockPosition().getY()) continue;
                if (layerType.get() == LayerType.LitematicaLayers && !LitematicaHelper.get().isPositionInRenderLayer(pos)) continue;
            }
            if (state.liquid() || state.isAir()) continue;
            if (!BlockUtils.canBreak(pos)) continue;
            if (avoidSpillingLiquid.get() && isLiquidTouching(pos)) continue;
            if (closestDistanceSq(mc.player.getEyePosition(), pos) > range.get() * range.get()) continue;
            if (listMode.get() != ListMode.Disabled) {
                if (listMode.get() == ListMode.Whitelist && !whitelist.get().contains(state.getBlock())) continue;
                if (listMode.get() == ListMode.Blacklist && blacklist.get().contains(state.getBlock())) continue;
            }
            blocksToBreak.add(pos);
        }

        // Sort the blocks / positions
        applySortMode(blocksToBreak);

        if(belowFeetLast.get()) {
            BlockPos p = mc.player.blockPosition();
            List<BlockPos> below = blocksToBreak.stream()
                .filter(pos -> pos.getX() == p.getX() && pos.getZ() == p.getZ() && pos.getY() < p.getY())
                .sorted(Comparator.comparingInt((BlockPos b) -> b.getY()).reversed())
                .toList();

            blocksToBreak.removeAll(below);
            blocksToBreak.addAll(below);
        }

        if (blocksToBreak.isEmpty() && pathfind.get() && nukerMode.get() != NukerMode.Highway) {
            if (wasBreaking) {
                wasBreaking = false;
                chunkScanRadius = -1;
                chunkScanRingIndex = 0;
                chunkScanGoal = null;
                chunkScanRingBest = null;
            }

            if (chunkScanGoal != null) {
                if (inRangeOf(chunkScanGoal, range.get())) {
                    PathingHelper.cancel();
                    chunkScanGoal = null;
                    chunkScanRingBest = null;
                    chunkScanRadius = 0;
                    chunkScanRingIndex = 0;
                } else if (!PathingHelper.isPathing()) {
                    // Baritone stopped (path failed or was cancelled) — re-evaluate and re-issue.
                    BlockPos standPos = findStandingPosForCandidate(chunkScanGoal);
                    if (standPos == null) {
                        chunkScanGoal = null;
                        chunkScanRingBest = null;
                    } else {
                        PathingHelper.pathNear(standPos, 1);
                    }
                }
            } else {
                if (chunkScanRadius == -1) {
                    chunkScanRadius = 0;
                    chunkScanRingIndex = 0;
                }

                int maxChunkRadius = pathfindChunkRange.get();
                ChunkPos playerChunk = mc.player.chunkPosition();

                for (int i = 0; i < chunksPerTick.get() && chunkScanRadius <= maxChunkRadius && chunkScanGoal == null; i++) {
                    ChunkPos toScan = getChunkInRing(playerChunk, chunkScanRadius, chunkScanRingIndex);
                    BlockPos candidate = scanChunkForBreakTarget(toScan);

                    // Track the closest candidate found so far within this ring
                    if (candidate != null) {
                        if (chunkScanRingBest == null || mc.player.distanceToSqr(
                                candidate.getX() + 0.5, candidate.getY() + 0.5, candidate.getZ() + 0.5)
                                < mc.player.distanceToSqr(
                                chunkScanRingBest.getX() + 0.5, chunkScanRingBest.getY() + 0.5, chunkScanRingBest.getZ() + 0.5)) {
                            chunkScanRingBest = candidate;
                        }
                    }

                    int ringSize = chunkScanRadius == 0 ? 1 : 8 * chunkScanRadius;
                    chunkScanRingIndex++;
                    if (chunkScanRingIndex >= ringSize) {
                        // Ring fully scanned — commit the best candidate or expand to next ring
                        chunkScanRingIndex = 0;
                        chunkScanRadius++;
                        if (chunkScanRingBest != null) {
                            BlockPos standPos = findStandingPosForCandidate(chunkScanRingBest);
                            if (standPos != null) {
                                chunkScanGoal = chunkScanRingBest;
                                PathingHelper.pathNear(standPos, 1);
                            }
                            chunkScanRingBest = null;
                        }
                    }
                }
            }
        }

        if (!blocksToBreak.isEmpty()) {
            wasBreaking = true;
            int count = 0;
            for (BlockPos pos : blocksToBreak) {
                BlockState state = mc.level.getBlockState(pos);

                if (getLastGlobalRate() >= Manager.globalPacketLimit.get() * 0.9 && noPacketKick.get()) break;
                if (recentBreakAttempts.containsKey(pos)) continue;

                KekMine.MineContext ctx = new KekMine.MineContext(pos, mc.level.getBlockState(pos), true);

                if (kekMine.isActive()) {
                    if (!kekStance.canBreak()) {
                        Direction face = closestFace(mc.player.getEyePosition(), pos);
                        if (ctx.isInstaBreakable) {
                            instantKekBlock(pos, face, false);
                            count++;
                        } else {
                            kekStance.handleBlockClick(pos, state, face, false);
                        }
                        recentBreakAttempts.put(pos, currentTick);
                    }
                } else {
                    kekStance.swapToBestTool(pos);
                    BlockUtils.breakBlock(pos, true);
                    count++;
                    if (!BlockUtils.canInstaBreak(pos)) break;
                }
                if (count >= bpt.get()) break;
            }

            // Re-sort the KekMine queue so the next pollFirst matches the current sort order.
            // Blocks queued in previous ticks may be stale-ordered as the player has moved.
            if (kekMine.isActive() && !kekStance.queue.isEmpty()) {
                List<BlockPos> queueList = new ArrayList<>(kekStance.queue);
                applySortMode(queueList);

                if(belowFeetLast.get()) {
                    BlockPos p = mc.player.blockPosition();
                    List<BlockPos> below = queueList.stream()
                        .filter(pos -> pos.getX() == p.getX() && pos.getZ() == p.getZ() && pos.getY() < p.getY())
                        .sorted(Comparator.comparingInt((BlockPos b) -> b.getY()).reversed())
                        .toList();

                    queueList.removeAll(below);
                    queueList.addAll(below);
                }

                kekStance.queue.clear();
                kekStance.queue.addAll(queueList);
            }
        }
    }

    /** Applies the selected {@link SortMode} to a list of positions in place. */
    private void applySortMode(List<BlockPos> list) {
        switch (sortMode.get()) {
            case Closest   -> list.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
            case Furthest  -> list.sort(Comparator.comparingDouble(p -> -mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
            case TopDown   -> list.sort(Comparator.comparingDouble(p -> -p.getY()));
            case BottomUp  -> list.sort(Comparator.comparingDouble(Vec3i::getY));
            case Efficient -> sortEfficient(list);
            case null, default -> {}
        }
    }

    /**
     * "Efficient" order, tuned for throughput. Blocks are ranked by, in priority:
     * <ol>
     *   <li>whether they break instantly — instant-mineable blocks are cleared first regardless of tool, since
     *       they're broken in bulk and don't tie up the primary/secondary break;</li>
     *   <li>whether the currently held tool is effective for them — so within each group we clear everything
     *       reachable with the tool in hand (e.g. all shovel blocks) before KekMine has to swap tools;</li>
     *   <li>raw break speed — faster (lower threshold / softer) blocks before slower ones.</li>
     * </ol>
     */
    private void sortEfficient(List<BlockPos> list) {
        if (mc.player == null || mc.level == null || list.isEmpty()) return;

        // Precompute a key per position so the comparator doesn't rebuild MineContexts on every comparison.
        Map<BlockPos, EffKey> keys = new HashMap<>();
        for (BlockPos pos : list) {
            BlockState state = mc.level.getBlockState(pos);
            boolean toolMatch = KekMine.heldToolEffectiveFor(state);
            KekMine.MineContext ctx = new KekMine.MineContext(pos, state, true);
            boolean insta = ctx.isInstaBreakable;
            keys.put(pos, new EffKey(toolMatch, insta, ctx.perTickDelta()));
        }

        list.sort(Comparator
            .comparingInt((BlockPos p) -> keys.get(p).insta() ? 0 : 1)     // instant-mineable first
            .thenComparingInt(p -> keys.get(p).toolMatch() ? 0 : 1)        // then held-tool blocks
            .thenComparingDouble(p -> -keys.get(p).delta()));             // faster break speed first
    }

    private record EffKey(boolean toolMatch, boolean insta, float delta) {}

    public static boolean isBreakingBehindOrBeside() {
        Direction8 dir = getPlayerInitialDirection();
        if (dir == null) return false;

        boolean isCardinal = dir == Direction8.NORTH || dir == Direction8.SOUTH
            || dir == Direction8.EAST || dir == Direction8.WEST;

        // Positions at and behind the player (f=0 forward, b=2 behind), no front blocks
        BlockPos[] zone = isCardinal
            ? getCardinalNukerPositions(0, 2)
            : getDiagonalNukerPositions(0, 2);
        Set<BlockPos> zoneSet = new HashSet<>(Arrays.asList(zone));

        // At intersections, rail slots outside the main tunnel band are suppressed (must
        // stay clear). The nuker breaks any block found there, but getDiagonalNukerPositions
        // only covers the inner band. Expand the zone so we stop while they're being cleared.
        HighwayState state = HighwayState.get();
        HighwayDetector.DetectedHighway detected = state.getDetectedHighway();
        if (detected != null && state.getPlayerY() != null) {
            int railY = state.getPlayerY();
            BlockPos[] railZone = isCardinal
                ? getCardinalPositions(0, 2, true, true)
                : getDiagonalPositions(0, 2, true, true);
            for (BlockPos pos : railZone) {
                if (pos.getY() == railY && HighwayDetector.isRailSuppressed(pos, detected)) {
                    zoneSet.add(pos);
                }
            }
        }

        // KekMine active primary/secondary
        BlockPos p = kekStance.getPrimaryPos();
        if (p != null && zoneSet.contains(p)) return true;
        p = kekStance.getSecondaryPos();
        if (p != null && zoneSet.contains(p)) return true;

        // Always check entire nuker queue if block was somehow forgotten or skipped, or failed to successfully double-mine
        for (BlockPos pos : blocksToBreak) {
            if (zoneSet.contains(pos)) return true;
        }
        return false;
    }

    public static List<BlockPos> getRadius(Shape shape, double radius) {
        List<BlockPos> positions = new ArrayList<>();
        Vec3 eyePos = mc.player.getEyePosition();

        int blockRadius = (int) Math.ceil(radius);

        for (int x = -blockRadius; x < blockRadius; x++) {
            for (int y = -blockRadius; y < blockRadius; y++) {
                for (int z = -blockRadius; z < blockRadius; z++) {
                    BlockPos pos = BlockPos.containing(eyePos.x + x, eyePos.y + y, eyePos.z + z);

                    if (!BlockUtils.canBreak(pos)) continue;

                    if (shape == Shape.Sphere) {
                        if (closestDistanceSq(eyePos, pos) <= radius * radius) {
                            positions.add(pos);
                        }
                    } else if (shape == Shape.Cube) {
                        positions.add(pos);
                    }
                }
            }
        }
        return positions;
    }

    /** Returns the squared distance from {@code eye} to the closest point on the unit block AABB at {@code pos}. */
    static double closestDistanceSq(Vec3 eye, BlockPos pos) {
        double cx = Math.max(pos.getX(), Math.min(eye.x, pos.getX() + 1.0));
        double cy = Math.max(pos.getY(), Math.min(eye.y, pos.getY() + 1.0));
        double cz = Math.max(pos.getZ(), Math.min(eye.z, pos.getZ() + 1.0));
        double dx = eye.x - cx, dy = eye.y - cy, dz = eye.z - cz;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Returns the block face closest to {@code eye}, used as the hit direction in break packets. */
    public static Direction closestFace(Vec3 eye, BlockPos pos) {
        double dx = eye.x - (pos.getX() + 0.5);
        double dy = eye.y - (pos.getY() + 0.5);
        double dz = eye.z - (pos.getZ() + 0.5);
        double adx = Math.abs(dx), ady = Math.abs(dy), adz = Math.abs(dz);
        if (adx >= ady && adx >= adz) return dx > 0 ? Direction.EAST  : Direction.WEST;
        if (ady >= adz)               return dy > 0 ? Direction.UP    : Direction.DOWN;
        return                               dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private ChunkPos getChunkInRing(ChunkPos center, int radius, int index) {
        if (radius == 0) return center;
        int cx = center.x(), cz = center.z();
        if (index < 2 * radius + 1)
            return new ChunkPos(cx - radius + index, cz - radius);
        index -= 2 * radius + 1;
        if (index < 2 * radius)
            return new ChunkPos(cx + radius, cz - radius + 1 + index);
        index -= 2 * radius;
        if (index < 2 * radius)
            return new ChunkPos(cx + radius - 1 - index, cz + radius);
        index -= 2 * radius;
        return new ChunkPos(cx - radius, cz + radius - 1 - index);
    }

    private BlockPos scanChunkForBreakTarget(ChunkPos chunk) {
        if (mc.level == null || mc.player == null) return null;
        if (!mc.level.hasChunk(chunk.x(), chunk.z())) return null;

        int minX = chunk.getMinBlockX(), maxX = chunk.getMaxBlockX();
        int minZ = chunk.getMinBlockZ(), maxZ = chunk.getMaxBlockZ();

        BlockPos closest = null;
        double closestDist = Double.MAX_VALUE;
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();

        if (nukerMode.get() == NukerMode.Litematica) {
            if (!LitematicaHelper.isLoaded()) return null;
            int minY = mc.level.getMinY();
            int maxY = mc.level.getMinY() + mc.level.getHeight() - 1;
            List<BlockPos> candidates = LitematicaHelper.get().getWrongBlocksInBox(
                new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ),
                !ignoreAir.get(), 64
            );
            for (BlockPos pos : candidates) {
                BlockState state = mc.level.getBlockState(pos);
                if (!applyLayerFilter(pos)) continue;
                if (!BlockUtils.canBreak(pos)) continue;
                if (avoidSpillingLiquid.get() && isLiquidTouching(pos)) continue;
                if (!applyListFilter(state)) continue;
                if (!hasGroundBelow(pos, 8)) continue;
                double dist = pos.distToLowCornerSqr(px, py, pz);
                if (dist < closestDist) { closestDist = dist; closest = pos; }
            }
        } else {
            List<BlockPos[]> selections = null;
            if (nukerMode.get() == NukerMode.BaritoneSelection) {
                selections = PathingHelper.getSelections();
                if (selections.isEmpty()) return null;
            }

            int feetY = mc.player.blockPosition().getY();
            int r = (int) Math.ceil(range.get());
            int minY = layerType.get() == LayerType.Flatten
                ? feetY
                : Math.max(mc.level.getMinY(), feetY - r);
            int maxY = Math.min(mc.level.getMinY() + mc.level.getHeight() - 1, feetY + r);

            BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = minY; y <= maxY; y++) {
                        mpos.set(x, y, z);
                        BlockState state = mc.level.getBlockState(mpos);
                        if (state.isAir() || state.liquid()) continue;
                        if (!BlockUtils.canBreak(mpos)) continue;
                        if (avoidSpillingLiquid.get() && isLiquidTouching(mpos)) continue;
                        if (!applyLayerFilter(mpos)) continue;
                        if (!applyListFilter(state)) continue;
                        if (selections != null && !isInsideAnySelection(mpos, selections)) continue;
                        if (!hasGroundBelow(mpos, 8)) continue;
                        double dist = mpos.distToLowCornerSqr(px, py, pz);
                        if (dist < closestDist) { closestDist = dist; closest = mpos.immutable(); }
                    }
                }
            }
        }
        return closest;
    }

    /**
     * Searches within mining range around {@code candidate} for the closest position
     * at the player's current Y that has a solid block directly below it, confirming
     * the candidate would be in mining range from there.
     * Returns null if the candidate is too far vertically or no solid ground exists nearby.
     */
    private BlockPos findStandingPosForCandidate(BlockPos candidate) {
        int playerY = mc.player.getBlockY();
        int r = (int) Math.ceil(range.get());
        double rangeSq = range.get() * range.get();

        int dy = playerY - candidate.getY();
        if ((double)(dy * dy) > rangeSq) return null;

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos.MutableBlockPos standMut = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos groundMut = new BlockPos.MutableBlockPos();

        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dy * dy + dz * dz > rangeSq) continue;

                int sx = candidate.getX() + dx, sz = candidate.getZ() + dz;
                groundMut.set(sx, playerY - 1, sz);
                BlockState ground = mc.level.getBlockState(groundMut);
                if (ground.isAir() || ground.liquid()) continue;

                standMut.set(sx, playerY, sz);
                double dist = standMut.distSqr(candidate);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = standMut.immutable();
                }
            }
        }

        return best;
    }

    /** Returns true if there is a solid (non-air, non-liquid) block within {@code depth} blocks below {@code pos}. */
    private boolean hasGroundBelow(BlockPos pos, int depth) {
        int bottom = mc.level.getMinY();
        int x = pos.getX(), z = pos.getZ();
        BlockPos.MutableBlockPos check = new BlockPos.MutableBlockPos(x, 0, z);
        for (int dy = 1; dy <= depth; dy++) {
            int y = pos.getY() - dy;
            if (y <= bottom) break;
            check.set(x, y, z);
            BlockState s = mc.level.getBlockState(check);
            if (!s.isAir() && !s.liquid()) return true;
        }
        return false;
    }

    private boolean applyLayerFilter(BlockPos pos) {
        if (layerType.get() == LayerType.Flatten && pos.getY() < mc.player.blockPosition().getY()) return false;
        if (layerType.get() == LayerType.LitematicaLayers
                && LitematicaHelper.isLoaded()
                && !LitematicaHelper.get().isPositionInRenderLayer(pos)) return false;
        return true;
    }

    private boolean applyListFilter(BlockState state) {
        if (listMode.get() == ListMode.Whitelist) return whitelist.get().contains(state.getBlock());
        if (listMode.get() == ListMode.Blacklist) return !blacklist.get().contains(state.getBlock());
        return true;
    }

    private static boolean isInsideAnySelection(BlockPos pos, List<BlockPos[]> selections) {
        for (BlockPos[] sel : selections) {
            BlockPos min = sel[0], max = sel[1];
            if (pos.getX() >= min.getX() && pos.getX() <= max.getX()
             && pos.getY() >= min.getY() && pos.getY() <= max.getY()
             && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()) return true;
        }
        return false;
    }

    private List<BlockPos> getBaritoneSelectionBlocks() {
        List<BlockPos> list = new ArrayList<>();
        if (mc.player == null || mc.level == null) return list;

        for (BlockPos[] selection : PathingHelper.getSelections()) {
            BlockPos min = selection[0];
            BlockPos max = selection[1];

            int regionMinX = Math.min(min.getX(), max.getX());
            int regionMinY = Math.min(min.getY(), max.getY());
            int regionMinZ = Math.min(min.getZ(), max.getZ());
            int regionMaxX = Math.max(min.getX(), max.getX());
            int regionMaxY = Math.max(min.getY(), max.getY());
            int regionMaxZ = Math.max(min.getZ(), max.getZ());

            // Clamp to 32 blocks around the player
            int px = mc.player.getBlockX();
            int py = mc.player.getBlockY();
            int pz = mc.player.getBlockZ();
            int minX = Math.max(regionMinX, px - 12);
            int minY = Math.max(regionMinY, py - 12);
            int minZ = Math.max(regionMinZ, pz - 12);
            int maxX = Math.min(regionMaxX, px + 12);
            int maxY = Math.min(regionMaxY, py + 12);
            int maxZ = Math.min(regionMaxZ, pz + 12);

            if (minX > maxX || minY > maxY || minZ > maxZ) continue;

            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        BlockPos pos = new BlockPos(x, y, z);

                        if (mc.level.getBlockState(pos).isAir() || mc.level.getBlockState(pos).liquid()) continue;
                        if (!list.contains(pos) && inRangeOf(pos, range.get())) list.add(pos);
                    }
                }
            }
        }
        return list;
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (globalRendering.get()) renderGroupedPositions(event, blocksToBreak);
        else renderGroupedPositions(event, blocksToBreak, renderColor.get(), renderColor.get(), ShapeMode.Lines);
    }

    public enum NukerMode {
        Normal,
        Highway,
        Litematica,
        BaritoneSelection
    }

    public enum Shape {
        Cube,
        Sphere
    }

    public enum ListMode {
        Disabled,
        Whitelist,
        Blacklist
    }
    public enum SortMode {
        None,
        Efficient,
        Closest,
        Furthest,
        TopDown,
        BottomUp
    }
    private enum LayerType {
        Normal,
        Flatten,
        LitematicaLayers
    }
}
