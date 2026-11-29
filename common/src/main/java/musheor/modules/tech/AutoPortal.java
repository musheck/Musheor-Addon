// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.RenderUtils;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PlacementEngine;
import musheor.utils.system.MusheorSystem;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static musheor.utils.manager.InventoryManager.countItemsInInventory;
import static musheor.utils.manager.InventoryManager.moveItemToHotbar;
import static musheor.utils.WorldUtils.inRange;
import static musheor.utils.internal.RateController.canInteract;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.PlayerUtils.setPressed;
import static musheor.modules.features.KekMine.kekStance;

public class AutoPortal extends Module {
    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final int OBSIDIAN_REQUIRED = 10;
    private static final int MAX_Y_OFFSET = 5;
    private static final float PITCH_PER_STEP = 45f / MAX_Y_OFFSET;

    private final Setting<Boolean> autoDisable = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("auto-disable")
        .description("Automatically disables the module when a portal is built")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> renderPos = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("render-portal")
        .description("Renders the portal's position")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> blockedColor = settings.getDefaultGroup().add(new ColorSetting.Builder()
        .name("blocked-color")
        .description("Color for positions that obstruct the portal")
        .defaultValue(new SettingColor(255, 45, 45, 220))
        .visible(renderPos::get)
        .build()
    );

    private final Setting<SettingColor> placeableColor = settings.getDefaultGroup().add(new ColorSetting.Builder()
        .name("placeable-color")
        .description("Color for frame blocks that can be placed from where you stand")
        .defaultValue(new SettingColor(45, 255, 45, 200))
        .visible(renderPos::get)
        .build()
    );

    private final Setting<SettingColor> outOfRangeColor = settings.getDefaultGroup().add(new ColorSetting.Builder()
        .name("out-of-range-color")
        .description("Color for frame blocks that can be placed but are out of reach")
        .defaultValue(new SettingColor(0, 225, 255, 200))
        .visible(renderPos::get)
        .build()
    );

    private enum Phase { CLEARING, PLACING, LIGHTING, DONE }

    private boolean locked;
    private Phase phase;
    private final List<BlockPos> framePositions = new ArrayList<>();
    private final List<BlockPos> interiorPositions = new ArrayList<>();
    private BlockPos litTarget;
    private int swapCooldown;
    private int currenTick;
    private int litAt;

    public AutoPortal() {
        super(musheor.MAIN, "auto-portal", "Automatically builds and lights a nether portal");
    }

    @Override
    public void onActivate() {
        locked = false;
        phase = Phase.PLACING;
        framePositions.clear();
        interiorPositions.clear();
        litTarget = null;
        swapCooldown = 0;
        currenTick = 0;
        litAt = 0;
        HighwayState.get().getRecentPlacementAttempts().clear();
        info("Right-click to confirm placement, left-click to cancel.");
    }

    @Override
    public void onDeactivate() {
        framePositions.clear();
        interiorPositions.clear();
        litTarget = null;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        currenTick++;

        HighwayState.get().getRecentPlacementAttempts().entrySet().removeIf(entry -> {
            BlockState targetState = mc.world.getBlockState(entry.getKey());
            if (targetState != null && mc.world.getBlockState(entry.getKey()).getBlock() == Blocks.OBSIDIAN) {
                return true;
            }

            return currenTick - entry.getValue() > Manager.placementTimeout.get();
        });

        if (swapCooldown > 0) swapCooldown--;

        // Left click cancels at any point, before or during the build.
        if (consumeClick(mc.options.attackKey)) {
            info(locked ? "Portal build cancelled." : "Portal placement cancelled.");
            toggle();
            return;
        }

        if (!locked) {
            // The preview follows the player's look until a right click confirms it.
            recomputeProposedLayout();
            if (!consumeClick(mc.options.useKey)) return;

            boolean blocked = isAnyPositionBlocked();
            if (blocked && !kekMineActive()) {
                warning("The portal is obstructed, clear the red blocks, enable kek-mine or pick another spot.");
                return;
            }
            if (blocked && hasUnbreakableObstruction()) {
                warning("The portal is obstructed by an unbreakable block, pick another spot.");
                return;
            }
            int obsidianCount = countItemsInInventory(Items.OBSIDIAN);
            if (obsidianCount < OBSIDIAN_REQUIRED) {
                error("Not enough obsidian (need %d, have %d), disabling.", OBSIDIAN_REQUIRED, obsidianCount);
                toggle();
                return;
            }
            if (!InvUtils.find(stack -> stack.getItem() == Items.FLINT_AND_STEEL).found()) {
                error("No flint and steel found in inventory, disabling.");
                toggle();
                return;
            }

            locked = true;
            phase = blocked ? Phase.CLEARING : Phase.PLACING;
            info(blocked ? "Position confirmed, clearing the obstructions..." : "Position confirmed, building portal...");
        }

        switch (phase) {
            case CLEARING -> tickClearing();
            case PLACING -> tickPlacing(currenTick);
            case LIGHTING -> tickLighting();
            case DONE -> tickDone();
        }
    }

    /**
     * Swallows the clicks queued on {@code key} so vanilla never acts on them (no block placed, no attack),
     * and releases the key so holding it doesn't keep using or mining either. True if it was clicked.
     */
    private boolean consumeClick(KeyBinding key) {
        boolean clicked = false;
        while (key.wasPressed()) clicked = true;
        if (clicked) setPressed(key, false);
        return clicked;
    }

    /**
     * Hands every obstruction in reach to kek-mine and waits until the frame and interior are clear. Placing
     * waits for this, so the obsidian swaps never fight kek-mine's tool swaps. Obstructions out of reach just
     * wait for the player to walk closer.
     */
    private void tickClearing() {
        if (!isAnyPositionBlocked()) {
            phase = Phase.PLACING;
            info("Obstructions cleared, building portal...");
            return;
        }
        if (!kekMineActive()) {
            error("Kek-mine was disabled while clearing the obstructions, disabling.");
            toggle();
            return;
        }

        for (BlockPos pos : obstructedPositions()) {
            if (!inRange(pos) || kekStance.isMining(pos)) continue;
            kekStance.handleBlockClick(pos, mc.world.getBlockState(pos), false);
        }
    }

    private void tickPlacing(int currentTick) {
        // Something new in the way (falling gravel, a placed block): clear it again before going on.
        if (kekMineActive() && isAnyPositionBlocked() && !hasUnbreakableObstruction()) {
            phase = Phase.CLEARING;
            return;
        }

        if (isFrameComplete()) {
            phase = Phase.LIGHTING;
            tickLighting();
            return;
        }
        if (swapCooldown > 0) return;

        // Bottom up, so each block is supported by the one placed just before it. The server applies the
        // clicks in order, so the whole frame goes out in one tick, as far as the interaction limit allows.
        List<BlockPos> todo = new ArrayList<>();
        for (BlockPos pos : framePositions) {
            if (HighwayState.get().getRecentPlacementAttempts().containsKey(pos)) continue;
            if (mc.world.getBlockState(pos).getBlock() == Blocks.OBSIDIAN) continue;
            if (!mc.world.getBlockState(pos).isReplaceable()) continue;
            if (!inRange(pos)) continue;
            todo.add(pos);
        }
        if (todo.isEmpty()) return;
        todo.sort(Comparator.comparingInt(BlockPos::getY));

        Set<BlockPos> placedNow = new HashSet<>();
        try (PlacementEngine.Batch batch = PlacementEngine.beginBatch(Blocks.OBSIDIAN, HighwayState.get().getPlacementType())) {
            if (!batch.ready()) {
                swapCooldown = Manager.swapDelay.get();
                return;
            }
            for (BlockPos pos : todo) {
                if (!canInteract()) break;
                if (!batch.place(pos, placementHit(pos, placedNow), true)) break;
                placedNow.add(pos);
                HighwayState.get().getRecentPlacementAttempts().put(pos, currentTick);
            }
        }

        // Every missing block went out this tick: light it straight after, the flint click reaches the server
        // behind the placements and finds the frame complete.
        if (!placedNow.isEmpty() && frameCompleteWith(placedNow) && HighwayState.get().getPlacementType() != MusheorSystem.PlacementType.Rotate) {
            phase = Phase.LIGHTING;
            tickLighting();
        }
    }

    /**
     * Clicks the face of a neighbour that is solid, or that was placed earlier this tick, so the placement is
     * supported like a normal click. Falls back to an air-place hit when there is nothing to click against.
     */
    private BlockHitResult placementHit(BlockPos pos, Set<BlockPos> placedNow) {
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = pos.offset(dir);
            if (!placedNow.contains(neighbor) && mc.world.getBlockState(neighbor).isReplaceable()) continue;
            Direction side = dir.getOpposite();
            Vec3d hitPos = Vec3d.ofCenter(neighbor).add(side.getOffsetX() * 0.5, side.getOffsetY() * 0.5, side.getOffsetZ() * 0.5);
            return new BlockHitResult(hitPos, side, neighbor, false);
        }
        return new BlockHitResult(Vec3d.ofCenter(pos), Direction.DOWN, pos, false);
    }

    private boolean frameCompleteWith(Set<BlockPos> placedNow) {
        for (BlockPos pos : framePositions) {
            if (!placedNow.contains(pos) && mc.world.getBlockState(pos).getBlock() != Blocks.OBSIDIAN) return false;
        }
        return true;
    }

    private void tickLighting() {
        if (litTarget == null || !inRange(litTarget)) return;
        if (swapCooldown > 0 || !canInteract()) return;

        FindItemResult inHotbar = InvUtils.findInHotbar(stack -> stack.getItem() == Items.FLINT_AND_STEEL);
        if (!inHotbar.found()) {
            if (!InvUtils.find(stack -> stack.getItem() == Items.FLINT_AND_STEEL).found()) {
                error("Lost flint and steel during build, disabling.");
                toggle();
                return;
            }
            moveItemToHotbar(Items.FLINT_AND_STEEL);
            swapCooldown = Manager.swapDelay.get();
            return;
        }

        boolean silent = Manager.silentPlace.get();
        InvUtils.swap(inHotbar.slot(), silent);

        BlockHitResult hit = new BlockHitResult(
            Vec3d.ofCenter(litTarget).add(0, 0.5, 0),
            Direction.UP,
            litTarget,
            false
        );
        mc.interactionManager.sendSequencedPacket(mc.world, sequence ->
            new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, hit, sequence));

        if (silent) InvUtils.swapBack();
        litAt = currenTick;
        phase = Phase.DONE;
    }

    private void tickDone() {
        if (isPortalLit()) {
            info("Portal built successfully!");
            if (autoDisable.get()) toggle();
            return;
        }
        // Give the server time to answer before lighting again, instead of clicking every tick.
        if (currenTick - litAt > Manager.placementTimeout.get()) phase = isFrameComplete() ? Phase.LIGHTING : Phase.PLACING;
    }

    private boolean isFrameComplete() {
        for (BlockPos pos : framePositions) {
            if (mc.world.getBlockState(pos).getBlock() != Blocks.OBSIDIAN) return false;
        }
        return true;
    }

    private boolean isPortalLit() {
        for (BlockPos pos : interiorPositions) {
            if (mc.world.getBlockState(pos).getBlock() == Blocks.NETHER_PORTAL) return true;
        }
        return false;
    }

    private Direction cardinalFromYaw(float yaw) {
        float n = ((yaw % 360) + 360) % 360;
        if (n >= 315 || n < 45)  return Direction.SOUTH;
        if (n < 135)             return Direction.WEST;
        if (n < 225)             return Direction.NORTH;
        return Direction.EAST;
    }

    private int yOffsetFromPitch(float pitch) {
        float clamped = Math.max(-45f, Math.min(45f, pitch));
        int step = Math.round(-clamped / PITCH_PER_STEP);
        return Math.max(-MAX_Y_OFFSET, Math.min(MAX_Y_OFFSET, step));
    }

    private void recomputeProposedLayout() {
        framePositions.clear();
        interiorPositions.clear();
        litTarget = null;

        BlockPos foot = mc.player.getBlockPos();
        Direction facing = cardinalFromYaw(mc.player.getYaw());
        int yOffset = yOffsetFromPitch(mc.player.getPitch());

        int fx = facing.getOffsetX();
        int fz = facing.getOffsetZ();
        int rx = -fz;
        int rz = fx;

        int planeX = foot.getX() + fx * 2;
        int planeZ = foot.getZ() + fz * 2;
        int baseY = foot.getY() + yOffset;

        for (int h = 0; h < 5; h++) {
            for (int w = -1; w <= 2; w++) {
                BlockPos pos = new BlockPos(planeX + rx * w, baseY + h, planeZ + rz * w);

                boolean isCorner = (h == 0 || h == 4) && (w == -1 || w == 2);
                boolean isInterior = (h >= 1 && h <= 3) && (w >= 0 && w <= 1);

                if (isCorner) continue;
                if (isInterior) interiorPositions.add(pos);
                else framePositions.add(pos);
            }
        }

        for (BlockPos pos : framePositions) {
            if (pos.getY() == baseY) { litTarget = pos; break; }
        }
    }

    private boolean isObstructed(BlockPos pos, boolean interior) {
        BlockState state = mc.world.getBlockState(pos);
        if (interior && (state.getBlock() == Blocks.NETHER_PORTAL || state.getBlock() == Blocks.FIRE)) return false;
        if (!interior && state.getBlock() == Blocks.OBSIDIAN) return false;
        return !state.isReplaceable();
    }

    private boolean isAnyPositionBlocked() {
        for (BlockPos pos : framePositions) if (isObstructed(pos, false)) return true;
        for (BlockPos pos : interiorPositions) if (isObstructed(pos, true)) return true;
        return false;
    }

    private List<BlockPos> obstructedPositions() {
        List<BlockPos> obstructed = new ArrayList<>();
        for (BlockPos pos : framePositions) if (isObstructed(pos, false)) obstructed.add(pos);
        for (BlockPos pos : interiorPositions) if (isObstructed(pos, true)) obstructed.add(pos);
        return obstructed;
    }

    private boolean hasUnbreakableObstruction() {
        for (BlockPos pos : obstructedPositions()) {
            if (mc.world.getBlockState(pos).getHardness(mc.world, pos) < 0) return true;
        }
        return false;
    }

    private boolean kekMineActive() {
        return kekStance != null && kekStance.isActive();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null) return;
        if (!renderPos.get()) return;
        if (framePositions.isEmpty() && interiorPositions.isEmpty()) return;

        List<BlockPos> blocked = new ArrayList<>();
        List<BlockPos> placeable = new ArrayList<>();
        List<BlockPos> outOfRange = new ArrayList<>();

        for (BlockPos pos : framePositions) {
            if (isObstructed(pos, false)) blocked.add(pos);
            // Obsidian already in place counts as done and is drawn with the reachable blocks.
            else if (mc.world.getBlockState(pos).getBlock() == Blocks.OBSIDIAN || inRange(pos)) placeable.add(pos);
            else outOfRange.add(pos);
        }
        // The interior only has to stay clear, so only what is in its way is drawn.
        for (BlockPos pos : interiorPositions) {
            if (isObstructed(pos, true)) blocked.add(pos);
        }

        RenderUtils.renderGroupedPositions(event, blocked, blockedColor.get(), blockedColor.get(), ShapeMode.Lines);
        RenderUtils.renderGroupedPositions(event, placeable, placeableColor.get(), placeableColor.get(), ShapeMode.Lines);
        RenderUtils.renderGroupedPositions(event, outOfRange, outOfRangeColor.get(), outOfRangeColor.get(), ShapeMode.Lines);
    }
}
