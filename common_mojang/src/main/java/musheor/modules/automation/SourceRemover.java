// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PlacementEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.modules.automation.KekNuker.*;
import static musheor.utils.internal.RateController.canInteract;
import static musheor.utils.manager.InventoryManager.moveItemToHotbar;
import static musheor.utils.manager.InventoryManager.prepareForPlacement;
import static musheor.utils.manager.InventoryManager.switchToItem;
import static musheor.utils.RenderUtils.renderGroupedPositions;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.system.MusheorSystem.debug;

public class SourceRemover extends Module {
    private final SettingGroup sgGeneral  = settings.getDefaultGroup();

    public static boolean isRemovingLavaSources() {
        return isRemovingLavaSources;
    }

    private final Setting<Boolean> onlySources = sgGeneral.add(new BoolSetting.Builder()
        .name("only-sources")
        .description("Only fills source blocks, not flowing fluids")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> fillLava = sgGeneral.add(new BoolSetting.Builder()
        .name("lava")
        .description("Fills lava source blocks")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> fillWater = sgGeneral.add(new BoolSetting.Builder()
        .name("water")
        .description("Fills water source blocks")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> fillBubbleColumn = sgGeneral.add(new BoolSetting.Builder()
        .name("bubble-column")
        .description("Fills bubble column source blocks")
        .defaultValue(false)
        .visible(fillWater::get)
        .build()
    );

    // Whitelist and blacklist
    private final Setting<ListMode> listMode = sgGeneral.add(new EnumSetting.Builder<ListMode>()
            .name("list-mode")
            .description("Selection mode.")
            .defaultValue(ListMode.None)
            .build()
    );

    private final Setting<List<Block>> whitelist = sgGeneral.add(new BlockListSetting.Builder()
            .name("whitelist")
            .description("The allowed blocks that it will use to fill up the lava.")
            .defaultValue(
                    Blocks.NETHERRACK,
                    Blocks.COBBLESTONE,
                    Blocks.DIRT,
                    Blocks.BLACKSTONE,
                    Blocks.OBSIDIAN
            )
            .visible(() -> listMode.get() == ListMode.Whitelist)
            .build()
    );

    private final Setting<List<Block>> blacklist = sgGeneral.add(new BlockListSetting.Builder()
            .name("blacklist")
            .description("The denied blocks that it not will use to fill up the lava.")
            .visible(() -> listMode.get() == ListMode.Blacklist)
            .build()
    );

    private final Setting<Boolean> allowRender = sgGeneral.add(new BoolSetting.Builder()
        .name("render")
        .description("Render source blocks in specific range")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> renderRange = sgGeneral.add(new IntSetting.Builder()
        .name("render-range")
        .description("Maximum range at which sourceblocks are rendered")
        .defaultValue(16)
        .sliderRange(1, 64)
        .visible(allowRender::get)
        .build()
    );

    private final List<BlockPos> liquidSources = new ArrayList<>();
    private int currentTick;
    private int swap;
    private int scanTimer = 0;
    public static boolean isRemovingLavaSources;

    public SourceRemover() {
        super(musheor.AUTOMATION, "source-filler", "Fill up lava and or water source blocks");
    }

    @Override
    public void onActivate() {
        HighwayState.get().getRecentPlacementAttempts().clear();
        currentTick = 0;
        scanTimer = 0;
        swap = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        if (isAttacking() || getIsEchestFarming()) return;

        currentTick++;
        cleanupRecentPlacements(currentTick, Blocks.AIR);

        if (++scanTimer > 5 && allowRender.get()) {
            scanTimer = 0;
            scanLiquidSources();
        }

        Item bestItem = null;
        for (int i = 0; i < 9; i++) {
            ItemStack itemStack = mc.player.getInventory().getItem(i);
            if (isValidFillItem(itemStack))
                bestItem = itemStack.getItem();
        }

        if (bestItem == null) {
            // Nothing usable in hotbar — try to pull one from main inventory.
            for (int i = 9; i < mc.player.getInventory().items.size(); i++) {
                ItemStack itemStack = mc.player.getInventory().getItem(i);
                if (isValidFillItem(itemStack)) {
                    moveItemToHotbar(itemStack.getItem());
                    return;
                }
            }
            return;
        }

        List<BlockPos> positions = getSourcesInRadius(Manager.placementRange.get());
        positions.sort(Comparator.comparingDouble(pos -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(pos))));

        boolean place = false;
        for (BlockPos pos : positions) {
            if (BlockUtils.canPlace(pos, true) && inRange(pos)) {
                RenderUtils.renderTickingBlock(pos, Color.PINK, Color.PINK, ShapeMode.Lines, 0, 1, false, false);
                place = true;
                break;
            }
        }

        if (swap > 0) {
            swap--;
            return;
        }

        // Place blocks
        if (place) {
            if (!prepareForPlacement(bestItem)) {
                swap = Manager.swapDelay.get();
                return;
            }

            for (BlockPos pos : positions) {
                if (BlockUtils.canPlace(pos, true)) {
                    Direction side = closestFace(mc.player.getEyePosition(), pos);
                        if (canInteract()) {
                            PlacementEngine.placeSingleBlock(pos, side, HighwayState.get().getPlacementType(), Manager.silentPlace.get());
                            HighwayState.get().getRecentPlacementAttempts().put(pos, currentTick);
                            debug("Filled liquid at %d, %d, %d with a distance of: %s", pos.getX(), pos.getY(), pos.getZ(), Math.sqrt(closestDistanceSq(mc.player.getEyePosition(), pos)));
                        } else break;

                }
            }
        }
    }

    private boolean isValidFillItem(ItemStack stack) {
        return (listMode.get() == ListMode.Blacklist && !blacklist.get().contains(Block.byItem(stack.getItem())))
            || (listMode.get() == ListMode.Whitelist && whitelist.get().contains(Block.byItem(stack.getItem())))
            || (listMode.get() == ListMode.None && stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock().defaultBlockState().isSolid());
    }

    public enum ListMode {
        None,
        Whitelist,
        Blacklist
    }

    private void scanLiquidSources() {
        if (mc.level == null || mc.player == null) return;

        liquidSources.clear();
        BlockPos playerPos = mc.player.blockPosition();
        int dist = renderRange.get();

        for (int x = -dist; x <= dist; x++) {
            for (int y = -dist; y <= dist; y++) {
                for (int z = -dist; z <= dist; z++) {
                    BlockPos pos = playerPos.offset(x, y, z);
                    if (mc.player.getEyePosition().distanceTo(new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) <= dist) {
                        var state = mc.level.getBlockState(pos);
                        var fluid = state.getFluidState();
                        if (onlySources.get() && !fluid.isSource()) continue;
                        if (fillLava.get() && (fluid.getType() == Fluids.LAVA || fluid.getType() == Fluids.FLOWING_LAVA))
                            liquidSources.add(pos);
                        if (fillWater.get() && (fluid.getType() == Fluids.WATER || fluid.getType() == Fluids.FLOWING_WATER)) {
                            if (state.getBlock() instanceof BubbleColumnBlock && !fillBubbleColumn.get()) continue;
                            liquidSources.add(pos);
                        }
                    }
                }
            }
        }
    }

    private List<BlockPos> getSourcesInRadius(double radius) {
        List<BlockPos> positions = new ArrayList<>();
        Vec3 eyePos = mc.player.getEyePosition();
        int blockRadius = (int) Math.ceil(radius);

        for (int x = -blockRadius; x < radius; x++) {
            for (int y = -blockRadius; y < blockRadius; y++) {
                for (int z = -blockRadius; z < blockRadius; z++) {
                    BlockPos pos = BlockPos.containing(eyePos.x + x, eyePos.y + y, eyePos.z + z);
                    BlockState blockState = mc.level.getBlockState(pos);
                    FluidState fluid = blockState.getFluidState();
                    if (fluid == null) continue;
                    if (closestDistanceSq(eyePos, pos) > radius * radius) continue;
                    if (onlySources.get() && !fluid.isSource()) continue;
                    if (fillWater.get() && (fluid.getType() == Fluids.WATER || fluid.getType() == Fluids.FLOWING_WATER)) {
                        if (blockState.getBlock() instanceof BubbleColumnBlock && !fillBubbleColumn.get()) continue;
                        positions.add(pos);
                    } else if (fillLava.get() && (fluid.getType() == Fluids.LAVA || fluid.getType() == Fluids.FLOWING_LAVA)) {
                        positions.add(pos);
                    }
                }
            }
        }
        return positions;
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (!allowRender.get() || liquidSources.isEmpty() || mc.level == null) return;
        renderGroupedPositions(event, liquidSources);
    }
}
