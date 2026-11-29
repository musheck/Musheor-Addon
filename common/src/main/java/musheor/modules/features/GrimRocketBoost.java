// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import musheor.musheor;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.util.math.Vec3d;

/**
 * Global rocket boost: while we're gliding under one of our own fireworks, forces velocity along the flight
 * direction at 'boost-speed', rescaled up to the per-axis box GrimAC allows. Independent of any fly module —
 * it works for plain elytra flight with hand-fired rockets, and on top of whatever module is firing them.
 *
 * The flight direction is the published server rotation when a fly module is steering (so CreativeFly's
 * WASD heading is honoured), otherwise the camera.
 */
public class GrimRocketBoost extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> boostSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("boost-speed")
        .description("Target speed in blocks/tick to fly at while boosting.")
        .defaultValue(1.65)
        .sliderRange(0.5, 2.5)
        .decimalPlaces(2)
        .build()
    );

    public GrimRocketBoost() {
        super(musheor.MAIN, "grim-rocket-boost", "While a rocket is active, aims velocity along your flight direction at 'boost-speed' then rescales it up to a per-axis box, so flying diagonally (e.g. north + up) boosts every axis at once and total speed passes the single-axis cap. Jitters yaw ±0.01°/tick so GrimAC credits the boost.");
    }

    private int boostTicks;
    private float lastBoostYaw, lastBoostPitch;
    // The exact rotation we last published, so we can recognise it as our own leftover next tick. Nothing
    // else clears RotationManager when no fly module is running, so without this the jittered yaw would
    // stay pinned on the wire after the rocket ends, and we'd read it back as the "flight" direction.
    private Float publishedYaw, publishedPitch;

    @Override
    public void onActivate() {
        boostTicks = 0;
        publishedYaw = null;
        publishedPitch = null;
        if (mc.player == null) return;
        lastBoostYaw = mc.player.getYaw();
        lastBoostPitch = mc.player.getPitch();
    }

    @Override
    public void onDeactivate() {
        releaseOwnRotation();
    }

    // LOWEST so it runs after every fly module's tick, using the flight rotation they published and
    // re-forcing the velocity every tick (gliding drag pulls it back down otherwise).
    @EventHandler(priority = EventPriority.LOWEST)
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        boostTicks++;

        // Drop last tick's publish if nobody has overwritten it — a fly module that ran this tick will have.
        releaseOwnRotation();

        if (!mc.player.isGliding()) return;
        if (!rocketActive()) return; // only while a rocket is actively controlling motion
        if (RotationManager.outranksMovement()) return;

        Float pendingYaw = RotationManager.getPendingYaw();
        Float pendingPitch = RotationManager.getPendingPitch();
        float flightYaw = pendingYaw != null ? pendingYaw : mc.player.getYaw();
        float flightPitch = pendingPitch != null ? pendingPitch : mc.player.getPitch();

        Vec3d look = mc.player.getRotationVector(flightPitch, flightYaw);
        mc.player.setVelocity(rescaleBoost(look.multiply(boostSpeed.get()), look));

        // Grim only credits firework velocity when rotation changes every tick. Jitter the SERVER yaw
        // ±0.01° (alternating, so it averages out) — the packet rotation moves, the camera never does.
        float yaw = flightYaw + (boostTicks % 2 == 0 ? 0.01f : -0.01f);
        if (RotationManager.setYaw(yaw, RotationManager.MOVEMENT)
            && RotationManager.setPitch(flightPitch, RotationManager.MOVEMENT)) {
            publishedYaw = yaw;
            publishedPitch = flightPitch;
        }

        lastBoostYaw = flightYaw;
        lastBoostPitch = flightPitch;
    }

    private void releaseOwnRotation() {
        if (publishedYaw == null) return;
        if (publishedYaw.equals(RotationManager.getPendingYaw())
            && publishedPitch.equals(RotationManager.getPendingPitch())) {
            RotationManager.clear();
        }
        publishedYaw = null;
        publishedPitch = null;
    }

    /**
     * A live firework we own, from any source (hand, another module, FlightManager). Falls back to
     * FlightManager's delay window for rockets it fired in Custom rocket-mode.
     */
    private boolean rocketActive() {
        for (Entity entity : mc.world.getEntities()) {
            if (entity instanceof FireworkRocketEntity rocket && rocket.getOwner() == mc.player) return true;
        }
        return FlightManager.hasRocket();
    }

    private Vec3d rescaleBoost(Vec3d motion, Vec3d look) {
        if (motion.lengthSquared() < 1e-6) return motion;
        if (mc.player.isTouchingWater()) return motion; // gliding physics differ in fluid; skip

        Vec3d currentLook = look.normalize();
        Vec3d lastLook = mc.player.getRotationVector(lastBoostPitch, lastBoostYaw).normalize();
        double a = 0.05; // anti tick-skipping floor

        double minX = Math.min(-a, currentLook.x) + Math.min(-a, lastLook.x);
        double minY = Math.min(-a, currentLook.y) + Math.min(-a, lastLook.y);
        double minZ = Math.min(-a, currentLook.z) + Math.min(-a, lastLook.z);
        double maxX = Math.max(a, currentLook.x) + Math.max(a, lastLook.x);
        double maxY = Math.max(a, currentLook.y) + Math.max(a, lastLook.y);
        double maxZ = Math.max(a, currentLook.z) + Math.max(a, lastLook.z);

        double threshold = Math.min(boostSpeed.get(), motion.length());
        minX = Math.max(-threshold, minX * threshold);
        minY = Math.max(-threshold, minY * threshold);
        minZ = Math.max(-threshold, minZ * threshold);
        maxX = Math.min(threshold, maxX * threshold);
        maxY = Math.min(threshold, maxY * threshold);
        maxZ = Math.min(threshold, maxZ * threshold);

        double gravity = mc.player.hasNoGravity() ? 0.0
            : (mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING) ? 0.01 : 0.08);
        Vec3d used = motion.add(0, -gravity, 0);

        double scaleX = Math.abs(used.x) < 1e-6 ? 0 : (used.x < 0 ? used.x / minX : used.x / maxX);
        double scaleY = Math.abs(used.y) < 1e-6 ? 0
            : (used.y < 0 ? (-used.y - gravity + 0.02) / (-minY) : (used.y + gravity + 0.02) / maxY);
        double scaleZ = Math.abs(used.z) < 1e-6 ? 0 : (used.z < 0 ? used.z / minZ : used.z / maxZ);

        double maxScale = Math.max(scaleX, Math.max(scaleY, scaleZ));
        if (maxScale < 1e-6 || maxScale > 1) return motion; // degenerate, or already at/over the box edge
        return motion.multiply(1.0 / maxScale);
    }
}
