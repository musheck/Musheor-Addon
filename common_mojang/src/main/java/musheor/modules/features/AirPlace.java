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
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static musheor.utils.WorldUtils.*;

public class AirPlace extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private static final Minecraft mc = Minecraft.getInstance();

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
        if (mc.player == null || mc.level == null) return;

        targetPos = computeTargetPos();

        boolean pressed = mc.options.keyUse.isDown();
        boolean justPressed = pressed && !wasPressed;
        wasPressed = pressed;

        if (!pressed) {
            holdTicks = 0;
            return;
        }

        if (targetPos == null) return;
        if (!(mc.player.getMainHandItem().getItem() instanceof BlockItem)
            && !(mc.player.getMainHandItem().getItem() instanceof SpawnEggItem)) return;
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
        if (mc.player == null || mc.level == null) return null;
        double r = customRange.get() ? range.get() : mc.player.blockInteractionRange();
        if (mc.getCameraEntity() == null) return null;
        HitResult hit = mc.getCameraEntity().pick(r, 0, false);
        if (!(hit instanceof BlockHitResult bhr)) return null;

        BlockPos hitPos = bhr.getBlockPos();
        // If the hit block itself is replaceable (e.g. tall grass), place right there
        if (mc.level.getBlockState(hitPos).canBeReplaced()) return hitPos;
        // Otherwise target the air block on the face we're looking at
        BlockPos adjacent = hitPos.relative(bhr.getDirection());
        return mc.level.getBlockState(adjacent).canBeReplaced() ? adjacent : null;
    }

    private void place(BlockPos pos) {
        // Construct the hit result the same way Printer does — target pos, face DOWN
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.DOWN, pos, false);

        predictiveSwapItemWithOffhand();
        sendSequencedBlockHit(InteractionHand.OFF_HAND, hit);
        predictiveSwapItemWithOffhand();

        // Instant client-side visual feedback before server confirms
        if (mc.player.getMainHandItem().getItem() instanceof BlockItem bi) {
            mc.level.setBlock(pos, bi.getBlock().defaultBlockState(), 3);
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.level == null || !render.get() || targetPos == null) return;
        if (!(mc.player.getMainHandItem().getItem() instanceof BlockItem)
            && !(mc.player.getMainHandItem().getItem() instanceof SpawnEggItem)) return;
        if (!mc.level.getBlockState(targetPos).canBeReplaced()) return;
        RenderUtils.renderSinglePosition(event, targetPos, Block.byItem(mc.player.getMainHandItem().getItem()));
    }
}
