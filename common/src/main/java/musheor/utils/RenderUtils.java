// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import it.unimi.dsi.fastutil.Pair;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;
import musheor.utils.system.MusheorSystem;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;
import java.util.stream.Collectors;

import static musheor.utils.system.MusheorSystem.Manager;

public class RenderUtils {

    /**
     * Main rendering method for List<Pair<BlockPos, Block>>
     */
    public static void renderGroupedBlocks(Render3DEvent event, List<Pair<BlockPos, Block>> blocks) {
        if (MinecraftClient.getInstance().player == null || MinecraftClient.getInstance().world == null) return;
        if (blocks == null || blocks.isEmpty()) return;

        boolean renderLines = Manager.renderLines.get() && (Manager.renderShape.get() == ShapeMode.Lines || Manager.renderShape.get() == ShapeMode.Both);
        boolean renderSides = Manager.renderSides.get() && (Manager.renderShape.get() == ShapeMode.Sides || Manager.renderShape.get() == ShapeMode.Both);

        if (!renderLines && !renderSides) return;

        if (Manager.renderType.get() == MusheorSystem.RenderType.Mapped)
            renderMappedBlocks(event, blocks, renderLines, renderSides);
        else
            renderStaticBlocks(event, blocks, renderLines, renderSides);
    }

    /**
     * Overload for when you only have positions - looks up blocks from the world
     * @param event The Render3DEvent
     * @param positions List of BlockPos to render
     */
    public static void renderGroupedPositions(Render3DEvent event, List<BlockPos> positions) {
        renderGroupedPositions(event, positions, null);
    }

    /**
     * Overload with optional default block - if provided, uses this block for all positions
     * instead of looking them up from the world
     * @param event The Render3DEvent
     * @param positions List of BlockPos to render
     * @param defaultBlock Optional - if provided, uses this block for all positions. If null, looks up from world
     */
    public static void renderGroupedPositions(Render3DEvent event, List<BlockPos> positions, Block defaultBlock) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        if (positions == null || positions.isEmpty()) return;

        List<Pair<BlockPos, Block>> blocks;

        if (defaultBlock != null) {
            // Use the provided default block for all positions
            blocks = positions.stream()
                .map(pos -> Pair.of(pos, defaultBlock))
                .collect(Collectors.toList());
        } else {
            // Look up blocks from the world
            blocks = positions.stream()
                .map(pos -> {
                    Block block = mc.world.getBlockState(pos).getBlock();
                    return Pair.of(pos, block);
                })
                .collect(Collectors.toList());
        }

        // Use the main rendering method
        renderGroupedBlocks(event, blocks);
    }

    public static void renderGroupedPositions(Render3DEvent event, List<BlockPos> positions, Color lineColor, Color sideColor, ShapeMode shapeMode) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        if (positions == null || positions.isEmpty()) return;

        boolean renderLines = shapeMode == ShapeMode.Lines || shapeMode == ShapeMode.Both;
        boolean renderSides = shapeMode == ShapeMode.Sides || shapeMode == ShapeMode.Both;
        if (!renderLines && !renderSides) return;

        Set<BlockPos> blockSet = new HashSet<>(positions);
        renderColorGroup(event, blockSet, renderLines, renderSides, lineColor, sideColor);
    }

    public static void renderSinglePosition(Render3DEvent event, BlockPos position) {
        renderGroupedPositions(event, List.of(position));
    }

    public static void renderSinglePosition(Render3DEvent event, BlockPos position, Block defaultBlock) {
        renderGroupedPositions(event, List.of(position), defaultBlock);
    }

    public static void renderSinglePosition(Render3DEvent event, BlockPos position, Color lineColor, Color sideColor, ShapeMode shapeMode) {
        renderGroupedPositions(event, List.of(position), lineColor, sideColor, shapeMode);
    }

    private static void renderMappedBlocks(
        Render3DEvent event,
        List<Pair<BlockPos, Block>> blocks,
        boolean renderLines,
        boolean renderSides
    ) {
        MinecraftClient mc = MinecraftClient.getInstance();

        // Group blocks by color
        Map<Integer, Set<BlockPos>> colorGroups = new HashMap<>();

        for (Pair<BlockPos, Block> pair : blocks) {
            BlockPos pos = pair.first();
            Block block = pair.second();

            // Get the MapColor for this block type
            BlockState state = block.getDefaultState();
            int mapColorId = state.getMapColor(mc.world, pos).color;

            colorGroups.computeIfAbsent(mapColorId, k -> new HashSet<>()).add(pos);
        }

        // Get alpha values from settings
        int lineAlpha = Manager.renderLineAlpha.get();
        int sideAlpha = Manager.renderSideAlpha.get();

        // Render each color group separately
        for (Map.Entry<Integer, Set<BlockPos>> entry : colorGroups.entrySet()) {
            int rgbColor = entry.getKey();
            Set<BlockPos> blockSet = entry.getValue();

            // Extract RGB components from the packed int
            int r = (rgbColor >> 16) & 0xFF;
            int g = (rgbColor >> 8) & 0xFF;
            int b = rgbColor & 0xFF;

            Color lineColor = new Color(r, g, b, lineAlpha);
            Color sideColor = new Color(r, g, b, sideAlpha);

            // Render outlines and sides for this color group
            renderColorGroup(event, blockSet, renderLines, renderSides, lineColor, sideColor);
        }
    }

    // ==================== STATIC COLOR RENDERING ====================

    private static void renderStaticBlocks(
        Render3DEvent event,
        List<Pair<BlockPos, Block>> blocks,
        boolean renderLines,
        boolean renderSides
    ) {
        // Create a set of all positions for neighbor checking
        Set<BlockPos> blockSet = blocks.stream()
            .map(Pair::first)
            .collect(Collectors.toSet());

        // Render all blocks with the same static color
        renderColorGroup(event, blockSet, renderLines, renderSides, Manager.renderLineColor.get(), Manager.renderSideColor.get());
    }

    // ==================== SHARED RENDERING LOGIC ====================

    private static void renderColorGroup(
        Render3DEvent event,
        Set<BlockPos> blockSet,
        boolean renderLines,
        boolean renderSides,
        Color lineColor,
        Color sideColor
    ) {
        MinecraftClient mc = MinecraftClient.getInstance();

        for (BlockPos pos : blockSet) {
            for (Direction side : Direction.values()) {
                BlockPos neighbor = pos.offset(side);

                // Only render faces that are exposed (no neighbor block)
                if (!blockSet.contains(neighbor)) {
                    if (renderLines) renderFaceOutline(event, pos, side, blockSet, lineColor);
                    if (renderSides) renderFaceSide(event, pos, side, sideColor);
                }
            }
        }
    }

    public static void renderFaceOutline(Render3DEvent event, BlockPos pos, Direction side, Set<BlockPos> blockSet, Color lineColor) {
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();

        switch (side) {
            case UP, DOWN -> {
                double fy = (side == Direction.UP) ? y + 1 : y;
                if (hasCommonNeighbor(pos, side, Direction.NORTH, blockSet)) event.renderer.line(x, fy, z, x + 1, fy, z, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.SOUTH, blockSet)) event.renderer.line(x, fy, z + 1, x + 1, fy, z + 1, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.WEST, blockSet)) event.renderer.line(x, fy, z, x, fy, z + 1, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.EAST, blockSet)) event.renderer.line(x + 1, fy, z, x + 1, fy, z + 1, lineColor);
            }
            case NORTH, SOUTH -> {
                double fz = (side == Direction.SOUTH) ? z + 1 : z;
                if (hasCommonNeighbor(pos, side, Direction.UP, blockSet)) event.renderer.line(x, y + 1, fz, x + 1, y + 1, fz, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.DOWN, blockSet)) event.renderer.line(x, y, fz, x + 1, y, fz, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.WEST, blockSet)) event.renderer.line(x, y, fz, x, y + 1, fz, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.EAST, blockSet)) event.renderer.line(x + 1, y, fz, x + 1, y + 1, fz, lineColor);
            }
            case WEST, EAST -> {
                double fx = (side == Direction.EAST) ? x + 1 : x;
                if (hasCommonNeighbor(pos, side, Direction.UP, blockSet)) event.renderer.line(fx, y + 1, z, fx, y + 1, z + 1, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.DOWN, blockSet)) event.renderer.line(fx, y, z, fx, y, z + 1, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.NORTH, blockSet)) event.renderer.line(fx, y, z, fx, y + 1, z, lineColor);
                if (hasCommonNeighbor(pos, side, Direction.SOUTH, blockSet)) event.renderer.line(fx, y, z + 1, fx, y + 1, z + 1, lineColor);
            }
        }
    }

    public static void renderFaceSide(Render3DEvent event, BlockPos pos, Direction side, Color sideColor) {
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();

        switch (side) {
            case UP -> event.renderer.quad(x, y + 1, z, x + 1, y + 1, z, x + 1, y + 1, z + 1, x, y + 1, z + 1, sideColor);
            case DOWN -> event.renderer.quad(x, y, z, x, y, z + 1, x + 1, y, z + 1, x + 1, y, z, sideColor);
            case NORTH -> event.renderer.quad(x, y, z, x + 1, y, z, x + 1, y + 1, z, x, y + 1, z, sideColor);
            case SOUTH -> event.renderer.quad(x, y, z + 1, x, y + 1, z + 1, x + 1, y + 1, z + 1, x + 1, y, z + 1, sideColor);
            case WEST -> event.renderer.quad(x, y, z, x, y + 1, z, x, y + 1, z + 1, x, y, z + 1, sideColor);
            case EAST -> event.renderer.quad(x + 1, y, z, x + 1, y, z + 1, x + 1, y + 1, z + 1, x + 1, y + 1, z, sideColor);
        }
    }

    public static boolean hasCommonNeighbor(BlockPos pos, Direction face, Direction edgeDir, Set<BlockPos> blockSet) {
        return !blockSet.contains(pos.offset(edgeDir)) || blockSet.contains(pos.offset(face).offset(edgeDir));
    }
}
