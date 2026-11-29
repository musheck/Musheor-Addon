// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;

import musheor.musheor;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.*;

import static musheor.utils.WorldUtils.airPlace;

public class SpongeBob extends Module {
    /*──────────────────────────────────────────────
                       SETTINGS
      ──────────────────────────────────────────────*/
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPreview = settings.createGroup("Preview");

    private final Setting<Integer> scanDistance = sgGeneral.add(new IntSetting.Builder()
        .name("scan-distance").description("Scan radius.")
        .defaultValue(16).min(4).sliderRange(4, 32).build()
    );

    private final Setting<Integer> placeReach = sgGeneral.add(new IntSetting.Builder()
        .name("place-reach").description("Maximum airPlace reach.")
        .defaultValue(5).min(1).sliderRange(1, 8).build()
    );

    private final Setting<Integer> placeDelay = sgGeneral.add(new IntSetting.Builder()
        .name("place-delay").description("Ticks between sponge placements.")
        .defaultValue(5).min(0).sliderRange(0, 20).build()
    );

    /* PREVIEW SETTINGS */
    private final Setting<Boolean> previewEnabled = sgPreview.add(new BoolSetting.Builder()
        .name("enabled").defaultValue(true).build()
    );

    private final Setting<ShapeMode> previewShape = sgPreview.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape").defaultValue(ShapeMode.Lines).build()
    );

    private final Setting<SettingColor> previewSideColor = sgPreview.add(new ColorSetting.Builder()
        .name("side-color").defaultValue(new SettingColor(255, 255, 0, 50))
        .visible(() -> previewShape.get() == ShapeMode.Sides || previewShape.get() == ShapeMode.Both)
        .build()
    );

    private final Setting<SettingColor> previewLineColor = sgPreview.add(new ColorSetting.Builder()
        .name("line-color").defaultValue(new SettingColor(255, 255, 0, 255))
        .visible(() -> previewShape.get() == ShapeMode.Lines || previewShape.get() == ShapeMode.Both)
        .build()
    );

    private final Setting<Integer> previewRefresh = sgPreview.add(new IntSetting.Builder()
        .name("refresh-delay").defaultValue(10).min(1).sliderRange(1, 60).build()
    );

    /* RUNTIME */
    private final List<BlockPos> previewPositions = new ArrayList<>();
    private int previewTimer = 0;
    private int delayTimer = 0;


    /*──────────────────────────────────────────────
                      MODULE LIFECYCLE
     ──────────────────────────────────────────────*/
    public SpongeBob() {
        super(musheor.AUTOMATION, "spongebob", "Clears water using optimized sponge logic.");
    }

    @Override
    public void onActivate() {
        previewPositions.clear();
        previewTimer = 0;
        delayTimer = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.world == null || mc.player == null) return;

        if (previewEnabled.get()) {
            previewTick();
            return;
        }

        runPlacementLogic();
    }

    /*──────────────────────────────────────────────
                            PREVIEW
      ──────────────────────────────────────────────*/
    private void previewTick() {
        if (++previewTimer < previewRefresh.get()) return;
        previewTimer = 0;
        previewPositions.clear();

        Set<BlockPos> water = new HashSet<>(scanWaterSources());
        if (water.isEmpty()) return;

        List<List<BlockPos>> clusters = clusterWater(new ArrayList<>(water));
        if (clusters.isEmpty()) return;

        // Simulate sponge placements (no real placement)
        for (List<BlockPos> cluster : clusters) {
            BlockPos center = computeClusterCenter(cluster);
            BlockPos reachable = findReachablePlacement(center);

            if (reachable != null) {
                previewPositions.add(reachable);
                removeClearedWater(water, reachable);  // important for spacing preview
            }
        }
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (!previewEnabled.get() || previewPositions.isEmpty()) return;

        for (BlockPos pos : previewPositions) {
            event.renderer.box(
                pos,
                previewSideColor.get(),
                previewLineColor.get(),
                previewShape.get(),
                0
            );
        }
    }

    /*────────── PLACEMENT TARGET INSIDE WATER ──────────*/
    private BlockPos computePlacementInsideWater(List<BlockPos> cluster) {
        if (cluster.isEmpty()) return null;

        // geometric center
        int sx = 0, sy = 0, sz = 0;
        for (BlockPos p : cluster) {
            sx += p.getX();
            sy += p.getY();
            sz += p.getZ();
        }
        BlockPos center = new BlockPos(
            sx / cluster.size(),
            sy / cluster.size(),
            sz / cluster.size()
        );

        // If center is a water source, use it
        if (mc.world.getFluidState(center).getFluid() == Fluids.WATER &&
            mc.world.getFluidState(center).isStill())
            return center;

        // Otherwise pick the closest water block to the center
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        Vec3d c = Vec3d.ofCenter(center);

        for (BlockPos p : cluster) {
            double dist = c.squaredDistanceTo(Vec3d.ofCenter(p));
            if (dist < bestDist) {
                bestDist = dist;
                best = p;
            }
        }

        return best;
    }


    /*──────────────────────────────────────────────
                     MAIN PLACEMENT LOGIC
     ──────────────────────────────────────────────*/
    private void runPlacementLogic() {
        List<BlockPos> water = scanWaterSources();
        if (water.isEmpty()) return;

        List<List<BlockPos>> clusters = clusterWater(water);

        for (List<BlockPos> cluster : clusters) {
            BlockPos target = computePlacementInsideWater(cluster);
            if (target == null) continue;

            // Reach check
            Vec3d eye = mc.player.getEyePos();
            if (eye.distanceTo(Vec3d.ofCenter(target)) > placeReach.get()) continue;

            if (++delayTimer < placeDelay.get()) return;
            delayTimer = 0;
            airPlace(target, Direction.DOWN);
        }
    }


    /*──────────────────────────────────────────────
                       SCANNING WATER
     ──────────────────────────────────────────────*/
    private List<BlockPos> scanWaterSources() {
        List<BlockPos> result = new ArrayList<>();
        BlockPos base = mc.player.getBlockPos();
        int r = scanDistance.get();

        for (int x = -r; x <= r; x++)
            for (int y = -r; y <= r; y++)
                for (int z = -r; z <= r; z++) {
                    BlockPos pos = base.add(x, y, z);

                    var fluid = mc.world.getFluidState(pos);
                    if (fluid.isStill() && fluid.getFluid() == Fluids.WATER)
                        result.add(pos);
                }

        return result;
    }

    /*──────────────────────────────────────────────
                      CLUSTERING  (O(n))
     ──────────────────────────────────────────────*/
    private List<List<BlockPos>> clusterWater(List<BlockPos> list) {
        List<List<BlockPos>> clusters = new ArrayList<>();
        Set<BlockPos> water = new HashSet<>(list);
        Set<BlockPos> visited = new HashSet<>();

        int R = 7;

        for (BlockPos start : water) {
            if (visited.contains(start)) continue;

            Queue<BlockPos> q = new ArrayDeque<>();
            List<BlockPos> cluster = new ArrayList<>();

            visited.add(start);
            q.add(start);

            while (!q.isEmpty()) {
                BlockPos cur = q.poll();
                cluster.add(cur);

                for (Direction d : Direction.values()) {
                    BlockPos nxt = cur.offset(d);
                    if (water.contains(nxt) && !visited.contains(nxt)) {
                        // limit cluster size by sponge radius
                        if (taxicab(start, nxt) <= R) {
                            visited.add(nxt);
                            q.add(nxt);
                        }
                    }
                }
            }

            clusters.add(cluster);
        }

        return clusters;
    }


    /*──────────────────────────────────────────────
                       HELPERS
     ──────────────────────────────────────────────*/
    private int taxicab(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) +
            Math.abs(a.getY() - b.getY()) +
            Math.abs(a.getZ() - b.getZ());
    }

    private BlockPos computeClusterCenter(List<BlockPos> c) {
        long sx = 0, sy = 0, sz = 0;
        int n = c.size();

        for (BlockPos p : c) {
            sx += p.getX();
            sy += p.getY();
            sz += p.getZ();
        }

        return new BlockPos((int)(sx / n), (int)(sy / n), (int)(sz / n));
    }

    private BlockPos findReachablePlacement(BlockPos target) {
        Vec3d eye = mc.player.getEyePos();
        int reach = placeReach.get();

        // try target
        if (isGoodPlacement(target, eye, reach)) return target;

        // try surrounding cube
        for (int dx = -4; dx <= 4; dx++)
            for (int dy = -4; dy <= 4; dy++)
                for (int dz = -4; dz <= 4; dz++) {
                    BlockPos p = target.add(dx, dy, dz);
                    if (isGoodPlacement(p, eye, reach)) return p;
                }

        return null;
    }

    private boolean isGoodPlacement(BlockPos pos, Vec3d eye, double reach) {
        if (eye.distanceTo(Vec3d.ofCenter(pos)) > reach) return false;

        BlockState s = mc.world.getBlockState(pos);

        // allow replacing water or replaceable blocks
        return s.getFluidState().isStill() ||
            s.isReplaceable();
    }

    private void removeClearedWater(Set<BlockPos> water, BlockPos sponge) {
        final int R = 7;
        water.removeIf(p -> taxicab(p, sponge) <= R);
    }
}
