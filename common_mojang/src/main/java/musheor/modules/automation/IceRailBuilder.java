// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import java.util.ArrayList;
import java.util.List;

import static musheor.utils.RenderUtils.renderGroupedPositions;
import static musheor.utils.WorldUtils.*;

public class IceRailBuilder extends Module {
    public IceRailBuilder() {
        super(musheor.AUTOMATION, "ice-rail-builder", "Semi-automated ice highway building");
    }

    private final Setting<Axis> axis = settings.getDefaultGroup().add(new EnumSetting.Builder<Axis>()
        .name("axis")
        .defaultValue(Axis.West)
        .build()
    );

    BlockPos alignmentX;
    BlockPos alignmentZ;
    List<BlockPos> icePositions = new ArrayList<>();
    List<BlockPos> scaffoldAndRailPositions = new ArrayList<>();

    @Override
    public void onActivate() {
        if (mc.player == null || mc.level == null) return;
        getAlignment(axis.get());
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        if (alignmentX != null) {
            // Highway = North or south
            //scaffoldAndRailPositions = getRailAndScaffoldPositions(false);
        }

        if (alignmentZ != null) {
            icePositions.clear();
            scaffoldAndRailPositions.clear();
            for(BlockPos pos : getIcePositions(true)) {
                if (mc.level.getBlockState(pos).getBlock() == Blocks.BLUE_ICE) continue;
                icePositions.add(pos.immutable());
            }

            for(BlockPos pos : getRailAndScaffoldPositions(true)) {
                if (!mc.level.getBlockState(pos).canBeReplaced()) continue;
                scaffoldAndRailPositions.add(pos.immutable());
            }

            if (!scaffoldAndRailPositions.isEmpty()) {
                placeBlocksFromList(scaffoldAndRailPositions, Blocks.NETHERRACK);
                return;
            }
            if (!icePositions.isEmpty()) {
                placeBlocksFromList(icePositions, Blocks.BLUE_ICE);
                return;
            }
        }
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null) return;

        renderGroupedPositions(event, scaffoldAndRailPositions, Blocks.NETHERRACK);
        renderGroupedPositions(event, icePositions, Blocks.BLUE_ICE);
    }

    private void getAlignment(Axis axis) {
        alignmentX = alignmentZ = null;
        switch (axis) {
            case North, East -> alignmentX = new BlockPos(0, 115, -200);
            case South, West -> alignmentZ = new BlockPos(-200, 115, 0);
        }
    }

    private List<BlockPos> getRailAndScaffoldPositions(boolean x) {
        List<BlockPos> positions = new ArrayList<>();

        if (x) {
            for (int i = -2; i < 2; i++) {
                positions.add(new BlockPos(mc.player.getBlockX() + i, 116, -201));
                positions.add(new BlockPos(mc.player.getBlockX() + i, 116, -198));
                positions.add(new BlockPos(mc.player.getBlockX() + i, 113, -199));
            }
        } else {
            // TODO north and south
        }

        return positions;
    }

    private List<BlockPos> getIcePositions(boolean x) {
        List<BlockPos> positions = new ArrayList<>();

        if (x) {
            for (int i = -5; i < 5; i++) {
                // Alternating pattern of ice / air
                if ((mc.player.getBlockX() + i) % 2 == 0) positions.add(new BlockPos(mc.player.getBlockX() + i, 115, -200));
            }
        } else {
            // TODO
        }

        return positions;
    }

    private enum Axis {
        North,
        East,
        South,
        West
    }
}
