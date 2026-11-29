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
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.BlockItem;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import static musheor.utils.WorldUtils.*;

public class AirPlace extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    private final Setting<Boolean> render = sgGeneral.add(new BoolSetting.Builder()
        .name("render")
        .description("Renders an overlay where the block will be placed.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> customRange = sgGeneral.add(new BoolSetting.Builder()
        .name("custom-range")
        .description("Use custom range for air place.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range")
        .description("Custom range to place at.")
        .visible(customRange::get)
        .defaultValue(4.5)
        .min(0)
        .sliderMax(6)
        .build()
    );

    // Ticks to wait before continuous placement kicks in when holding right-click
    private static final int HOLD_DELAY = 4;

    private BlockPos targetPos = null;
    private boolean wasPressed = false;
    private int holdTicks = 0;

    public AirPlace() {
        super(musheor.MAIN, "airplace", "Place blocks mid-air");
    }

    @Override
    public void onActivate() {
        wasPressed = false;
        holdTicks = 0;
        targetPos = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        targetPos = computeTargetPos();

        boolean pressed = mc.options.useKey.isPressed();
        boolean justPressed = pressed && !wasPressed;
        wasPressed = pressed;

        if (!pressed) {
            holdTicks = 0;
            return;
        }

        if (targetPos == null) return;
        if (!(mc.player.getMainHandStack().getItem() instanceof BlockItem)
            && !(mc.player.getMainHandStack().getItem() instanceof SpawnEggItem)) return;
        if (!BlockUtils.canPlace(targetPos, true)) return;

        if (justPressed) {
            holdTicks = 0;
            place(targetPos);
        } else {
            holdTicks++;
            if (holdTicks >= HOLD_DELAY) {
                holdTicks = 0;
                place(targetPos);
            }
        }
    }

    private BlockPos computeTargetPos() {
        if (mc.player == null || mc.world == null) return null;
        double r = customRange.get() ? range.get() : mc.player.getBlockInteractionRange();
        if (mc.getCameraEntity() == null) return null;
        HitResult hit = mc.getCameraEntity().raycast(r, 0, false);
        if (!(hit instanceof BlockHitResult bhr)) return null;

        BlockPos hitPos = bhr.getBlockPos();
        // If the hit block itself is replaceable (e.g. tall grass), place right there
        if (mc.world.getBlockState(hitPos).isReplaceable()) return hitPos;
        // Otherwise target the air block on the face we're looking at
        BlockPos adjacent = hitPos.offset(bhr.getSide());
        return mc.world.getBlockState(adjacent).isReplaceable() ? adjacent : null;
    }

    private void place(BlockPos pos) {
        // Construct the hit result the same way Printer does — target pos, face DOWN
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.DOWN, pos, false);

        predictiveSwapItemWithOffhand();
        sendSequencedBlockHit(Hand.OFF_HAND, hit);
        predictiveSwapItemWithOffhand();

        // Instant client-side visual feedback before server confirms
        if (mc.player.getMainHandStack().getItem() instanceof BlockItem bi) {
            mc.world.setBlockState(pos, bi.getBlock().getDefaultState(), 3);
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null || !render.get() || targetPos == null) return;
        if (!(mc.player.getMainHandStack().getItem() instanceof BlockItem)
            && !(mc.player.getMainHandStack().getItem() instanceof SpawnEggItem)) return;
        if (!mc.world.getBlockState(targetPos).isReplaceable()) return;
        RenderUtils.renderSinglePosition(event, targetPos, Block.getBlockFromItem(mc.player.getMainHandStack().getItem()));
    }
}
