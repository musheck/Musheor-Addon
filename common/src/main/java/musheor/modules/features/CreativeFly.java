// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.ChestSwap;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.musheor;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.util.math.Vec3d;

/**
 * Directional ("creative") elytra flight: WASD/space/shift map to discrete heading and pitch offsets that
 * are published server-side only, so your camera keeps pointing wherever the mouse does while the player
 * moves in the pressed direction.
 *
 * Straight-line cruising with no directional input is {@link KekFly}'s job — this module is purely the
 * control-style mode, so neither module carries a mode switch anymore.
 */
public class CreativeFly extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGrim = settings.createGroup("Grim");

    private final Setting<HoverMode> hover = sgGeneral.add(new EnumSetting.Builder<HoverMode>()
        .name("hover")
        .defaultValue(HoverMode.FullStop)
        .build()
    );

    private final Setting<Boolean> autoSwap = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-swap")
        .description("Automatically swaps to your elytra when activating")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoSwapBack = sgGeneral.add(new BoolSetting.Builder()
        .name("swap-back")
        .description("Automatically swaps back to your chestplate when deactivating")
        .defaultValue(true)
        .visible(autoSwap::get)
        .build()
    );

    private final Setting<Boolean> pauseOnGround = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-on-ground")
        .description("Pauses when the player is touching the ground")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> fakeFly = sgGrim.add(new BoolSetting.Builder()
        .name("fake-fly")
        .description("Allows you to fly without having an elytra equipped (requires elytra in the hotbar)")
        .defaultValue(false)
        .build()
    );

    public static CreativeFly fly;

    public CreativeFly() {
        super(musheor.MAIN, "creative-fly", "Creative flight, but in survival, optimized for GrimAC");
        fly = this;
    }

    private boolean flip;
    private Vec3d hoverPos;
    private boolean hadInput;
    private static final int ANTI_KICK_INTERVAL = 60;
    private static final double ANTI_KICK_DROP = 0.0313;
    private int ticksSinceDrop;

    @Override
    public void onActivate() {
        FlightManager.reset();
        if (FlightManager.invalid()) {
            ChatUtils.info("§cNo elytra found, disabling...");
            this.toggle();
            return;
        }
        // Bind before the swap check below: fake-fly deliberately keeps the chestplate on, so the elytra
        // swap must see the setting already in effect.
        FlightManager.bindFakeFly(this, fakeFly::get);
        if (mc.player == null || mc.world == null) return;
        if (autoSwap.get() && !fakeFly.get()) {
            if (!(mc.player.getEquippedStack(EquipmentSlot.CHEST).getItem().equals(Items.ELYTRA))) {
                Modules.get().get(ChestSwap.class).swap();
            }
        }
        if (mc.player.isOnGround()) mc.player.jump();
        flip = false;
        hoverPos = null;
        hadInput = false;
    }

    @Override
    public void onDeactivate() {
        RotationManager.clear();
        FlightManager.stop();
        if (mc.player == null || mc.world == null) {
            FlightManager.unbindFakeFly(this);
            return;
        }
        mc.player.setNoGravity(false);
        hoverPos = null;
        if (autoSwap.get() && autoSwapBack.get() && !fakeFly.get()) {
            Modules.get().get(ChestSwap.class).swap();
        } else FlightManager.glide();
        // Unbind last, so the glide() above still runs as fake-fly if that is what we were flying as.
        FlightManager.unbindFakeFly(this);
    }

    // Fake-fly paces its elytra deploys off the server's glide clears; see FlightManager.
    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        FlightManager.onPacketReceive(event);
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        FlightManager.onGameLeft();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null) return;
        RotationManager.release(RotationManager.MOVEMENT);

        // Called before FlightManager ticks, movement is checked and rotation is applied
        if (pauseOnGround.get() && mc.player.isOnGround()) {
            FlightManager.pauseFakeFly();
            return;
        }

        FlightManager.tick();

        boolean up = mc.options.jumpKey.isPressed();
        boolean down = mc.options.sneakKey.isPressed();
        boolean w = mc.options.forwardKey.isPressed();
        boolean a = mc.options.leftKey.isPressed();
        boolean s = mc.options.backKey.isPressed();
        boolean d = mc.options.rightKey.isPressed();
        boolean any = up || down || w || a || s || d;
        hadInput = any;
        float cameraYaw = mc.player.getYaw();

        if (any) {
            if (hoverPos != null) {
                mc.player.setPosition(hoverPos.x, hoverPos.y, hoverPos.z);
                mc.player.setVelocity(Vec3d.ZERO);
                mc.player.setNoGravity(false);
                mc.player.resetPosition();
                hoverPos = null;
            }

            float flightYaw = cameraYaw;
            if (w && a) flightYaw -= 45;
            else if (w && d) flightYaw += 45;
            else if (s && a) flightYaw -= 135;
            else if (s && d) flightYaw += 135;
            else if (a) flightYaw -= 90;
            else if (d) flightYaw += 90;
            else if (s) flightYaw += 180;

            float flightPitch = -1f;
            if (up && (w || a || s || d)) flightPitch = -45f;
            else if (up) flightPitch = -90f;
            else if (down && (w || a || s || d)) flightPitch = 45f;
            else if (down) flightPitch = 90f;

            RotationManager.setServerYaw(flightYaw);
            RotationManager.setServerPitch(flightPitch);
            RotationManager.setMoveMode(RotationManager.MoveMode.Forward, RotationManager.MOVEMENT);
        }

        if (hoverPos == null || fakeFly.get()) {
            FlightManager.glide();
        }

        if (!any) {
            if (hover.get() != HoverMode.FullStop) {
                if (FlightManager.hasRocket()) {
                    float flightYaw = cameraYaw;
                    float flightPitch = -1f;
                    if (hover.get() == HoverMode.FlipHorizontal) {
                        if (flip) flightYaw += 180f;
                    } else if (hover.get() == HoverMode.FlipVertical) {
                        flightPitch = flip ? -90f : 90f;
                    }
                    flip = !flip;

                    RotationManager.setServerYaw(flightYaw);
                    RotationManager.setServerPitch(flightPitch);
                }
                // Unconditional: Persistent refreshes while a rocket is still live, and tryRocket() decides that.
                FlightManager.tryRocket();
            } else hover();
        } else {
            FlightManager.tryRocket();
        }
    }

    private void hover() {
        if (hoverPos == null) {
            hoverPos = VersionHelper.get().getPlayerPos();
            ticksSinceDrop = 0;
        }

        if (++ticksSinceDrop >= ANTI_KICK_INTERVAL && !FlightManager.hasRocket()) {
            ticksSinceDrop = 0;
            hoverPos = hoverPos.subtract(0, ANTI_KICK_DROP, 0);
        }
        mc.player.setVelocity(Vec3d.ZERO);
        mc.player.setNoGravity(true);
        mc.player.setPosition(hoverPos.x, hoverPos.y, hoverPos.z);
        FlightManager.tryRocket();
    }

    public static boolean start() {
        return FlightManager.started();
    }

    public enum HoverMode {
        FullStop,
        FlipHorizontal,
        FlipVertical
    }
}
