// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import musheor.musheor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;


public class PortalSpawnESP extends Module {
    private final AtomicBoolean scanning = new AtomicBoolean(false);
    private final List<BlockPos> portals = new CopyOnWriteArrayList<>();

    public final Setting<BlockPos> target = settings.getDefaultGroup().add(new BlockPosSetting.Builder()
        .name("Target Position")
        .description("Block position to look around for possible / valid portal spawn locations.")
        .defaultValue(new BlockPos(0,0,0))
        .build()
    );

    @SuppressWarnings("unused")
    private final Setting<Integer> radius = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("radius")
        .description("The range at which portal locations are scanned and rendered.")
        .sliderRange(8, 128)
        .defaultValue(32)
        .build()
    );
    @SuppressWarnings("unused")
    private final Setting<ShapeMode> shape = settings.getDefaultGroup().add(new EnumSetting.Builder<ShapeMode>()
        .name("shape")
        .description("How the blocks scheduled for placement are rendered.")
        .defaultValue(ShapeMode.Both)
        .build()
    );
    private final Setting<SettingColor> lineColor = settings.getDefaultGroup().add(new ColorSetting.Builder()
        .name("line-color")
        .description("Color of blocks scheduled for placement.")
        .defaultValue(new SettingColor(25, 25, 225, 255))
        .build()
    );

    @SuppressWarnings("unused")
    private final Setting<SettingColor> sideColor = settings.getDefaultGroup().add(new ColorSetting.Builder()
        .name("render-placements-side-color")
        .description("Side color of blocks scheduled for placement.")
        .defaultValue(new SettingColor(25, 25, 225, 25))
        .build()
    );

    public PortalSpawnESP() {
        super(musheor.AUTOMATION, "portal-spawn-esp", "Client-side scan for where a Nether portal could spawn.");
    }

    @Override
    public void onDeactivate() {
        portals.clear();
        scanning.set(false);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) {
            portals.clear();
            scanning.set(false);
            return;
        }

        if (scanning.compareAndSet(false, true)) {
            new Thread(this::scanForPortals, "PortalScanThread").start();
        }
    }

    private void scanForPortals() {
        Level world = mc.level;
        assert mc.player != null && world != null;
        BlockPos center = target.get();
        int horizontalRadius = radius.get();
        int yMin = world.getMinY();

        List<BlockPos> newPortals = new ArrayList<>();

        // Iterate a 16-block square around player on the X/Z plane
        for (BlockPos.MutableBlockPos candidate : BlockPos.spiralAround(center, horizontalRadius, Direction.EAST, Direction.SOUTH)) {
            int x = candidate.getX();
            int z = candidate.getZ();
            int surfaceY = world.getHeight(Types.MOTION_BLOCKING, x, z);
            int yMax = Math.min(surfaceY, center.getY() + horizontalRadius);

            // Scan from top down in this column
            for (int y = yMax; y >= yMin; y--) {
                candidate.set(x, y, z);
                if (isValidPortalLocation(candidate)) {
                    newPortals.add(candidate.immutable());
                    break;
                }
            }
        }

        portals.clear();
        portals.addAll(newPortals);
        scanning.set(false);
    }

    private boolean isValidPortalLocation(BlockPos.MutableBlockPos basePos) {
        List<BlockPos> requiredSolidBlocks = new ArrayList<>();
        requiredSolidBlocks.add(basePos);
        requiredSolidBlocks.add(basePos.relative(Direction.NORTH, 1));
        requiredSolidBlocks.add(basePos.relative(Direction.NORTH, 2));
        requiredSolidBlocks.add(basePos.relative(Direction.NORTH, 3));

        for (BlockPos pos : requiredSolidBlocks) {
            assert mc.level != null;
            if (!mc.level.getBlockState(pos).isFaceSturdy(mc.level, pos, Direction.UP)) {
                return false;
            }
        }

        for (BlockPos pos : requiredSolidBlocks) {
            for (int i = 1; i < 5; i++) {
                if (!mc.level.getBlockState(pos.above(i)).isAir()) {
                    return false;
                }
            }
        }
        return true;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {

        for (BlockPos portalBase : portals) {
            for (int i = 0; i < 5; i++) {
                event.renderer.box(portalBase.relative(Direction.NORTH, i), sideColor.get(), lineColor.get(), shape.get(), 0);
            }
        }
    }
}
