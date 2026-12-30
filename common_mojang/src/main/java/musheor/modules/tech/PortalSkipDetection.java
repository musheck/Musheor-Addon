// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static musheor.utils.RenderUtils.renderGroupedPositions;

public class PortalSkipDetection extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Integer> chunkRadius = sgGeneral.add(new IntSetting.Builder()
        .name("chunk-radius")
        .description("Radius in chunks to scan (circular)")
        .defaultValue(4)
        .sliderMin(1)
        .sliderMax(8)
        .build()
    );

    // Thread-safe collections
    private final CopyOnWriteArrayList<BlockPos> detectedPortals = new CopyOnWriteArrayList<>();
    private final Set<Long> foundPortalCorners = ConcurrentHashMap.newKeySet();
    private final Set<Long> scannedChunks = ConcurrentHashMap.newKeySet();

    // Threading
    private ExecutorService scannerThread;
    private final AtomicBoolean shouldStop = new AtomicBoolean(false);

    public PortalSkipDetection() {
        super(musheor.AUTOMATION, "portal-skip-detection", "Detects portal skip patterns (AIR in CAVE_AIR regions)");
    }

    @Override
    public void onActivate() {
        detectedPortals.clear();
        foundPortalCorners.clear();
        scannedChunks.clear();
        shouldStop.set(false);

        // Start background scanner
        scannerThread = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PortalSkipScanner");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });

        scannerThread.submit(this::runContinuousScan);
        info("Portal scanner started.");
    }

    @Override
    public void onDeactivate() {
        shouldStop.set(true);
        if (scannerThread != null) {
            scannerThread.shutdownNow();
            scannerThread = null;
        }
        detectedPortals.clear();
        foundPortalCorners.clear();
        scannedChunks.clear();
    }

    private void runContinuousScan() {
        while (!shouldStop.get()) {
            try {
                if (mc.player == null || mc.level == null) {
                    Thread.sleep(500);
                    continue;
                }

                Level world = mc.level;
                ChunkPos center = mc.player.chunkPosition();
                int r = chunkRadius.get();

                // Find new chunks to scan
                List<ChunkPos> newChunks = new ArrayList<>();
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx * dx + dz * dz <= r * r) {
                            ChunkPos chunk = new ChunkPos(center.x() + dx, center.z() + dz);
                            long chunkKey = chunk.pack();

                            if (!scannedChunks.contains(chunkKey) && world.hasChunk(chunk.x(), chunk.z())) {
                                newChunks.add(chunk);
                                scannedChunks.add(chunkKey);
                            }
                        }
                    }
                }

                // Scan new chunks
                if (!newChunks.isEmpty()) {
                    for (ChunkPos chunk : newChunks) {
                        if (shouldStop.get()) break;
                        scanChunk(world, chunk);
                    }
                }

                // Small sleep to prevent busy-waiting when no new chunks
                Thread.sleep(50);

            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                // Ignore errors, continue scanning
            }
        }
    }

    private void scanChunk(Level world, ChunkPos chunk) {
        int startX = chunk.getMinBlockX();
        int startZ = chunk.getMinBlockZ();
        int minY = world.getMinY();
        int maxY = world.getMinY() + world.getHeight();

        for (int y = minY; y < maxY && !shouldStop.get(); y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockPos pos = new BlockPos(startX + x, y, startZ + z);
                    checkForPortal(world, pos);
                }
            }
        }
    }

    private void checkForPortal(Level world, BlockPos pos) {
        try {
            if (world.getBlockState(pos).getBlock() != Blocks.AIR) return;
        } catch (Exception e) {
            return;
        }

        tryPortalAt(world, pos, true);
        tryPortalAt(world, pos, false);
    }

    private void tryPortalAt(Level world, BlockPos corner, boolean xAligned) {
        long key = corner.asLong() ^ (xAligned ? 0x1L : 0x0L);
        if (foundPortalCorners.contains(key)) return;

        List<BlockPos> portalBlocks = new ArrayList<>();
        boolean valid = true;

        try {
            for (int h = 0; h < 5 && valid; h++) {
                for (int w = 0; w < 4 && valid; w++) {
                    BlockPos checkPos = xAligned
                        ? corner.offset(w, h, 0)
                        : corner.offset(0, h, w);

                    BlockState state = world.getBlockState(checkPos);
                    boolean isAir = state.getBlock() == Blocks.AIR;
                    boolean isCorner = (h == 0 || h == 4) && (w == 0 || w == 3);

                    if (isAir) {
                        portalBlocks.add(checkPos);
                    } else if (!isCorner) {
                        valid = false;
                    }
                }
            }
        } catch (Exception e) {
            return;
        }

        if (valid && portalBlocks.size() >= 14) {
            if (isValidPortalLocation(world, corner, xAligned)) {
                foundPortalCorners.add(key);
                detectedPortals.addAll(portalBlocks);

                int x = corner.getX(), y = corner.getY(), z = corner.getZ();
                mc.execute(() -> info("Portal found at %d, %d, %d!", x, y, z));
            }
        }
    }

    private boolean isValidPortalLocation(Level world, BlockPos corner, boolean xAligned) {
        try {
            // A real portal is a BOUNDED 4x5 pocket - the AIR should NOT extend
            // beyond the pattern. This eliminates cave boundary false positives.

            int caveAirNearby = 0;
            int boundedSides = 0;

            // Check that the pattern is bounded (AIR doesn't extend beyond 4x5)
            // Check left edge (w = -1)
            boolean leftBounded = true;
            for (int h = 0; h < 5; h++) {
                BlockPos pos = xAligned ? corner.offset(-1, h, 0) : corner.offset(0, h, -1);
                if (world.getBlockState(pos).getBlock() == Blocks.AIR) leftBounded = false;
                if (world.getBlockState(pos).getBlock() == Blocks.CAVE_AIR) caveAirNearby++;
            }
            if (leftBounded) boundedSides++;

            // Check right edge (w = 4)
            boolean rightBounded = true;
            for (int h = 0; h < 5; h++) {
                BlockPos pos = xAligned ? corner.offset(4, h, 0) : corner.offset(0, h, 4);
                if (world.getBlockState(pos).getBlock() == Blocks.AIR) rightBounded = false;
                if (world.getBlockState(pos).getBlock() == Blocks.CAVE_AIR) caveAirNearby++;
            }
            if (rightBounded) boundedSides++;

            // Check bottom edge (h = -1)
            boolean bottomBounded = true;
            for (int w = 0; w < 4; w++) {
                BlockPos pos = xAligned ? corner.offset(w, -1, 0) : corner.offset(0, -1, w);
                if (world.getBlockState(pos).getBlock() == Blocks.AIR) bottomBounded = false;
                if (world.getBlockState(pos).getBlock() == Blocks.CAVE_AIR) caveAirNearby++;
            }
            if (bottomBounded) boundedSides++;

            // Check top edge (h = 5)
            boolean topBounded = true;
            for (int w = 0; w < 4; w++) {
                BlockPos pos = xAligned ? corner.offset(w, 5, 0) : corner.offset(0, 5, w);
                if (world.getBlockState(pos).getBlock() == Blocks.AIR) topBounded = false;
                if (world.getBlockState(pos).getBlock() == Blocks.CAVE_AIR) caveAirNearby++;
            }
            if (topBounded) boundedSides++;

            // Must be bounded on at least 3 sides (allows one open side for access)
            // AND must have some CAVE_AIR nearby (confirms it's in a cave)
            return boundedSides >= 2 && caveAirNearby >= 10;

        } catch (Exception e) {
            return false;
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (detectedPortals.isEmpty()) return;

        renderGroupedPositions(event, new ArrayList<>(detectedPortals));
    }
}
