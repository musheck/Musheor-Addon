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
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.world.Dimension;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.manager.FlightManager;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

/**
 * Rocket-assisted glide cruiser. Steering is left to the player — the module handles takeoff, keeping us
 * gliding, rockets, and optionally holding a Y level.
 *
 * Directional (control-style) flight lives in {@link CreativeFly} instead, so the two modules no longer
 * carry two copies of the same mode switch.
 */
public class KekFly extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGrim = settings.createGroup("Grim");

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

    public final Setting<Boolean> lockY = sgGeneral.add(new BoolSetting.Builder()
        .name("lock-y")
        .description("Steer the player's pitch each tick to maintain a target Y level while gliding.")
        .defaultValue(false)
        .build()
    );

    public final Setting<Integer> targetY = sgGeneral.add(new IntSetting.Builder()
        .name("y-level")
        .description("The Y level to maintain when lock-y is enabled.")
        .defaultValue(350)
        .sliderRange(64, 512)
        .visible(lockY::get)
        .build()
    );

    private final Setting<Boolean> fakeFly = sgGrim.add(new BoolSetting.Builder()
        .name("fake-fly")
        .description("Allows you to fly while wearing a chestplate")
        .defaultValue(false)
        .build()
    );

    public static KekFly fly;

    public KekFly() {
        super(musheor.MAIN, "kek-fly", "ZOOM thru the air, or even on ground...");
        fly = this;
    }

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
        if (mc.player == null || mc.level == null) return;
        if (autoSwap.get() && !fakeFly.get()
            && !mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            Modules.get().get(ChestSwap.class).swap();
        }
        if (mc.player.onGround()) mc.player.jumpFromGround();
    }

    @Override
    public void onDeactivate() {
        FlightManager.stop();
        if (mc.player == null || mc.level == null) {
            FlightManager.unbindFakeFly(this);
            return;
        }
        mc.player.setNoGravity(false);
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
        FlightManager.tick(); // still inside the launch delay
        FlightManager.glide();
        if (lockY.get()) applyYLock();
        FlightManager.tryRocket();
    }

    private void applyYLock() {
        if (mc.player.onGround()) return;
        if (PlayerUtils.getDimension() == Dimension.Nether) return;
        double deltaY = targetY.get() - mc.player.getY();
        float desiredPitch = (float) Math.toDegrees(Math.atan2(-deltaY, 16.0));
        desiredPitch = Math.max(-45f, Math.min(45f, desiredPitch));
        mc.player.setXRot(desiredPitch);
    }

    public static boolean start() {
        return FlightManager.started();
    }
}
