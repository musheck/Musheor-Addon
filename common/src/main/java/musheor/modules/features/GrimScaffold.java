// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.RenderUtils;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PlacementEngine;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static musheor.utils.manager.InventoryManager.switchToItem;
import static musheor.utils.internal.RateController.canInteract;
import static musheor.utils.system.MusheorSystem.Manager;

public class GrimScaffold extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    private final Setting<List<Block>> allowBlocklist = sgGeneral.add(new BlockListSetting.Builder()
        .name("allowed-blocks")
        .description("Which blocks scaffold is allowed to place")
        .defaultValue(Blocks.OBSIDIAN, Blocks.NETHERRACK)
        .build()
    );

    private final Setting<Boolean> expand = sgGeneral.add(new BoolSetting.Builder()
        .name("expand")
        .description("Extend the scaffold area beyond directly under your feet")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> expandRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("expand-range")
        .description("How many blocks to expand the scaffold area")
        .defaultValue(2)
        .sliderRange(1, 5)
        .decimalPlaces(1)
        .visible(expand::get)
        .build()
    );

    private final Setting<Boolean> expandOnlyForward = sgGeneral.add(new BoolSetting.Builder()
        .name("expand-forward-only")
        .description("Only expand in the direction you are currently facing")
        .defaultValue(true)
        .visible(expand::get)
        .build()
    );

    private final Setting<Boolean> render = sgGeneral.add(new BoolSetting.Builder()
        .name("render")
        .description("Renders an overlay where blocks will be placed")
        .defaultValue(true)
        .build()
    );

    private final List<BlockPos> renderPositions = new ArrayList<>();
    private Block currentBlock = null;

    public GrimScaffold() {
        super(musheor.MAIN, "simple-scaffold", "Place blocks under your feet, even if you are mid-air");
    }

    @Override
    public void onActivate() {
        renderPositions.clear();
        currentBlock = null;
    }

    @Override
    public void onDeactivate() {
        renderPositions.clear();
        currentBlock = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        currentBlock = findHotbarBlock();
        renderPositions.clear();

        List<BlockPos> toPlace = buildScaffoldPositions();
        toPlace.removeIf(pos -> !BlockUtils.canPlace(pos, true));

        if (render.get()) renderPositions.addAll(toPlace);
        if (currentBlock == null || toPlace.isEmpty()) return;

        if (!(mc.player.getMainHandStack().getItem() instanceof BlockItem bi
              && bi.getBlock() == currentBlock)) {
            // Must carry the silent flag: a plain switchToItem clears InvUtils.previousSlot, which
            // leaves the engine's swapBack with nothing to restore and makes the swap permanent.
            switchToItem(currentBlock.asItem(), Manager.silentPlace.get());
        }

        for (BlockPos pos : toPlace) {
            if (!canInteract()) break;
            PlacementEngine.placeSingleBlock(pos, Direction.UP, HighwayState.get().getPlacementType(), Manager.silentPlace.get());
        }
    }

    private Block findHotbarBlock() {
        ItemStack main = mc.player.getMainHandStack();
        if (main.getItem() instanceof BlockItem bi
                && allowBlocklist.get().contains(bi.getBlock())
                && !main.isEmpty()) {
            return bi.getBlock();
        }
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.getItem() instanceof BlockItem bi
                    && allowBlocklist.get().contains(bi.getBlock())
                    && !s.isEmpty()) {
                return bi.getBlock();
            }
        }
        return null;
    }

    private List<BlockPos> buildScaffoldPositions() {
        List<BlockPos> positions = new ArrayList<>();
        // Use a set to deduplicate across current, expand, and prediction
        Set<BlockPos> seen = new HashSet<>();

        BlockPos below = mc.player.getBlockPos().down();
        if (seen.add(below)) positions.add(below);

        // Expand around current position
        if (expand.get()) {
            int range = (int) Math.ceil(expandRange.get());
            double rangeSq = expandRange.get() * expandRange.get();
            Direction facing = mc.player.getHorizontalFacing();

            if (expandOnlyForward.get()) {
                for (int i = 1; i <= range; i++) {
                    BlockPos p = new BlockPos(
                        below.getX() + facing.getOffsetX() * i,
                        below.getY(),
                        below.getZ() + facing.getOffsetZ() * i
                    );
                    if (seen.add(p)) positions.add(p);
                }
            } else {
                for (int x = -range; x <= range; x++) {
                    for (int z = -range; z <= range; z++) {
                        if (x == 0 && z == 0) continue;
                        if (x * x + z * z > rangeSq) continue;
                        BlockPos p = below.add(x, 0, z);
                        if (seen.add(p)) positions.add(p);
                    }
                }
            }
        }

        return positions;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() || renderPositions.isEmpty()) return;
        Block b = currentBlock != null ? currentBlock : Blocks.OBSIDIAN;
        RenderUtils.renderGroupedPositions(event, renderPositions, b);
    }
}
