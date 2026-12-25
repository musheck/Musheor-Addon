// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.PlaySoundEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3d;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import meteordevelopment.meteorclient.systems.modules.player.AutoGap;
import meteordevelopment.meteorclient.systems.modules.player.ChestSwap;

import meteordevelopment.meteorclient.systems.modules.world.Timer;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.compat.XearoHelper;
import musheor.modules.automation.highway.HighwayNavigator;
import musheor.modules.automation.highway.HighwayRouter;
import musheor.musheor;
import musheor.utils.BouncePitchOptimizer;
import musheor.utils.manager.InventoryManager;
import musheor.utils.WorldUtils;
import musheor.utils.WorldUtils.Direction8;
import musheor.utils.internal.PathingHelper;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.PongHold;
import musheor.utils.manager.RotationManager;
import musheor.utils.system.HighwayNetworkManager;
import musheor.utils.system.MusheorSystem;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedDataHandler;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static musheor.utils.PlayerUtils.setPressed;
import static musheor.utils.PlayerUtils.unpress;
import static musheor.utils.WorldUtils.Direction8.fromYaw;
import static musheor.utils.WorldUtils.Direction8.getYawFromD8;
import static musheor.utils.WorldUtils.getDirection;

public class KekBounce extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGrim  = settings.createGroup("Grim");
    private final SettingGroup sgRotation  = settings.createGroup("Rotation");
    private final SettingGroup sgObstaclePasser = settings.createGroup("Obstacle-Passer");
    private final SettingGroup sgRepair  = settings.createGroup("Auto-Repair");
    private final SettingGroup sgNavigate  = settings.createGroup("2bNav");

    public enum Mode { Simple, Advanced}
    public enum YawLock {Onactivate, Snap, Custom, Disable }
    private enum StartPos { OnActivate, Custom }


    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Simple: freeform bounce. Navigate: Set and follows temporary waypoints created using Xearo")
        .defaultValue(Mode.Simple)
        .build()
    );

    private final Setting<Boolean> muteSwapSounds = sgGeneral.add(new BoolSetting.Builder()
        .name("mute-swap-sounds")
        .description("Mutes the armour equip and elytra wind sounds that fake-fly's swaps would play every hop.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> fakeFly = sgGrim.add(new BoolSetting.Builder()
        .name("fake-fly")
        .description("Bounce while wearing a chestplate. Keeps the elytra in your hotbar and only puts it on for the instant the glide is started, so it takes no durability. Yields the hand to AutoEat/AutoGap while they eat, and takes it back when they are done.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> toggleElytra = sgGeneral.add(new BoolSetting.Builder()
        .name("toggle-elytra")
        .description("Equips an elytra on activate, and a chestplate on deactivate.")
        .defaultValue(true)
        .visible(() -> !fakeFly.get())
        .build()
    );

    private final Setting<Integer> fakeFlyHold = sgGrim.add(new IntSetting.Builder()
        .name("fake-fly-hold")
        .description("Max ticks to keep gliding after the server ends the glide, holding back pongs meanwhile. 0 re-deploys mid-air instead.")
        .defaultValue(12)
        .sliderRange(0, 20)
        .min(0)
        .visible(() -> false)
        .build()
    );

    private final Setting<Boolean> lockPitch = sgRotation.add(new BoolSetting.Builder()
        .name("lock-pitch")
        .description("Whether to lock your pitch when bouncing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> variablePitch = sgRotation.add(new BoolSetting.Builder()
        .name("variable-pitch")
        .description("Changes the pitch every tick to the one that builds the most speed (about 18% faster than a fixed 72.4). Only the server-side rotation moves, your camera stays free.")
        .defaultValue(false)
        .visible(lockPitch::get)
        .onChanged(value -> { if (value) pitchPolicy(); })
        .build()
    );

    private final Setting<Double> pitch = sgRotation.add(new DoubleSetting.Builder()
        .name("pitch")
        .description("Degrees of pitch to lock to")
        .defaultValue(72.4)
        .sliderRange(-90, 90)
        .decimalPlaces(2)
        .visible(() -> lockPitch.get() && !variablePitch.get())
        .build()
    );

    private final Setting<YawLock> yawLock = sgRotation.add(new EnumSetting.Builder<YawLock>()
        .name("yaw-lock")
        .description("Snap on activation, Snap to nearest axis, configure custom value or disable.")
        .defaultValue(YawLock.Onactivate)
        .build()
    );

    private final Setting<Double> yaw = sgRotation.add(new DoubleSetting.Builder()
        .name("yaw")
        .description("Degrees of yaw to lock to")
        .defaultValue(0)
        .sliderRange(-180, 180)
        .decimalPlaces(2)
        .visible(() -> yawLock.get() == YawLock.Custom)
        .build()
    );

    private final Setting<Boolean> simpleObstaclePasser = sgObstaclePasser.add(new BoolSetting.Builder()
        .name("simple-obstacle-passer")
        .description("Uses baritone to pass obstacles and aligns you to your starting position when enabling the module")
        .defaultValue(false)
        .build()
    );

    private final Setting<StartPos> startPosType = sgObstaclePasser.add(new EnumSetting.Builder<StartPos>()
        .name("start-pos-type")
        .description("Automatic or custom starting position for aligning with obstacle-passer")
        .defaultValue(StartPos.OnActivate)
        .visible(() -> mode.get() == Mode.Simple && simpleObstaclePasser.get())
        .build()
    );

    private final Setting<Height> targetHeight = sgObstaclePasser.add(new EnumSetting.Builder<Height>()
        .name("target-y")
        .description("The Y level to bounce at.")
        .defaultValue(Height.Auto)
        .visible(simpleObstaclePasser::get)
        .build()
    );

    private final Setting<Integer> targetY = sgObstaclePasser.add(new IntSetting.Builder()
        .name("y-level")
        .description("The Y level to bounce at.")
        .defaultValue(120)
        .sliderRange(-64, 120)
        .visible(() -> simpleObstaclePasser.get() && targetHeight.get() == Height.Manual)
        .build()
    );

    private final Setting<BlockPos> startPos = sgObstaclePasser.add(new BlockPosSetting.Builder()
        .name("custom-start-pos")
        .description("The position to align with when using the custom starting position option.")
        .defaultValue(new BlockPos(0,0,0))
        .visible(() -> mode.get() == Mode.Simple && simpleObstaclePasser.get() && startPosType.get() == StartPos.Custom)
        .onChanged(value -> startingPos = value)
        .build()
    );

    private final Setting<Integer> distance = sgObstaclePasser.add(new IntSetting.Builder()
        .name("distance")
        .description("The distance to set the baritone goal for path realignment.")
        .defaultValue(8)
        .visible(simpleObstaclePasser::get)
        .build()
    );

    private final Setting<Integer> stuckWindow = sgObstaclePasser.add(new IntSetting.Builder()
        .name("stuck-window")
        .description("Ticks over which your progress is measured to decide whether you are stuck.")
        .defaultValue(30)
        .sliderRange(10, 100)
        .min(5)
        .visible(simpleObstaclePasser::get)
        .build()
    );

    private final Setting<Double> stuckDistance = sgObstaclePasser.add(new DoubleSetting.Builder()
        .name("stuck-distance")
        .description("You count as stuck when you moved less than this many blocks over the stuck window.")
        .defaultValue(4)
        .sliderRange(0.5, 20)
        .decimalPlaces(1)
        .min(0)
        .visible(simpleObstaclePasser::get)
        .build()
    );

    private final Setting<Integer> setbackLimit = sgObstaclePasser.add(new IntSetting.Builder()
        .name("setback-limit")
        .description("You count as stuck after this many server setbacks (rubberbands) within the stuck window. 0 disables.")
        .defaultValue(3)
        .sliderRange(0, 10)
        .min(0)
        .visible(simpleObstaclePasser::get)
        .build()
    );

    // Navigate settings
    private final Setting<Boolean> showEta = sgNavigate.add(new BoolSetting.Builder()
        .name("show-eta")
        .description("Displays and calculates arrival time above the player's hotbar.")
        .defaultValue(true)
        .visible(() -> XearoHelper.isLoaded() && FabricLoader.getInstance().isModLoaded("xaeroplus") && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Boolean> renderPathOnMap = sgNavigate.add(new BoolSetting.Builder()
        .name("render-path-on-map")
        .description("Displays your current navigation path on your minimap / worldmap.")
        .defaultValue(true)
        .visible(() -> XearoHelper.isLoaded() && FabricLoader.getInstance().isModLoaded("xaeroplus") && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Double> approachRadius = sgNavigate.add(new DoubleSetting.Builder()
        .name("approach-radius")
        .description("Start slowing down when within this many blocks of a waypoint.")
        .defaultValue(64)
        .sliderRange(16, 256)
        .decimalPlaces(0)
        .visible(() -> XearoHelper.isLoaded() && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Double> arriveRadius = sgNavigate.add(new DoubleSetting.Builder()
        .name("arrive-radius")
        .description("Consider a waypoint reached when within this many blocks.")
        .defaultValue(32)
        .sliderRange(8, 128)
        .decimalPlaces(0)
        .visible(() -> XearoHelper.isLoaded() && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Integer> alignTimeoutTicks = sgNavigate.add(new IntSetting.Builder()
        .name("align-timeout")
        .description("Ticks to spend aligning yaw before bouncing anyway.")
        .defaultValue(40)
        .sliderRange(10, 100)
        .visible(() -> XearoHelper.isLoaded() && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Double> yawToleranceDeg = sgNavigate.add(new DoubleSetting.Builder()
        .name("yaw-tolerance")
        .description("Degrees of yaw error considered close enough to start bouncing.")
        .defaultValue(4.0)
        .sliderRange(1, 20)
        .decimalPlaces(1)
        .visible(() -> XearoHelper.isLoaded() && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Integer> transitionGoalDist = sgNavigate.add(new IntSetting.Builder()
        .name("transition-distance")
        .description("Baritone goal distance when walking an intersection.")
        .defaultValue(8)
        .sliderRange(1, 32)
        .visible(() -> XearoHelper.isLoaded() && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Integer> settleTicks = sgNavigate.add(new IntSetting.Builder()
        .name("settle-ticks")
        .description("Ticks to wait at an intersection after arriving before resuming bounce.")
        .defaultValue(10)
        .sliderRange(0, 40)
        .visible(() -> XearoHelper.isLoaded() && mode.get() == Mode.Advanced)
        .build()
    );

    private final Setting<Boolean> repairElytra = sgRepair.add(new BoolSetting.Builder()
        .name("repair-elytra")
        .description("Uses experience bottles to repair your elytra.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> elytraMinThresholdPercent = sgRepair.add(new IntSetting.Builder()
        .name("damage-threshold-%")
        .description("At what durability percentage should it start repairing the elytra.")
        .defaultValue(5)
        .sliderRange(0, 100)
        .visible(repairElytra::get)
        .build()
    );

    private final Setting<Integer> elytraMaxThresholdPercent = sgRepair.add(new IntSetting.Builder()
        .name("repair-threshold-%")
        .description("At what durability percentage should it stop repairing the elytra.")
        .defaultValue(90)
        .sliderRange(0, 100)
        .visible(repairElytra::get)
        .build()
    );

    private final Setting<String> server = sgGeneral.add(new StringSetting.Builder()
        .name("server")
        .description("Which server's highway network to use. Must match a key in the remote config (e.g. \"2b2t\").")
        .defaultValue("2b2t")
        .onChanged(value -> {
            HighwayNetworkManager mgr = HighwayNetworkManager.getInstance();

            // If the manager hasn't finished loading yet, accept the value optimistically —
            // it will be validated again on the next change once data is available.
            if (!mgr.isLoaded()) {
                warning("Highway configs are still loading — server key will be validated once loaded.");
                return;
            }

            if (!mgr.getServerNames().contains(value)) {
                // Reject and revert to default
                error("Unknown server \"(highlight)%s(default)\". Known servers: (highlight)%s(default).",
                    value,
                    String.join(", ", mgr.getServerNames())
                );
            }
        })
        .visible(() -> false)
        .build()
    );

    public KekBounce() {
        super(musheor.AUTOMATION, "kek-bounce", "Elytra bounce module with some extra juice.");
    }

    /** Hard limit on a single obstacle pass before we take control back from Baritone. */
    private static final int PASS_TIMEOUT_TICKS = 200;
    /** Ticks of normal bouncing after a pass ends before another one may start. */
    private static final int PASS_COOLDOWN_TICKS = 20;

    private Direction8 facingDirection;
    private int        passTicks;
    private int        passCooldown;
    private boolean    paused;
    private boolean    repairing;
    /**
     * Yaw captured at activation for {@link YawLock#Onactivate}, or null when there is nothing locked.
     * A Float rather than a sentinel float: {@code player.getYaw()} is never wrapped, it accumulates as
     * you turn, so a player who had spun left enough sat below any negative sentinel — the lock then
     * silently published nothing, yawOr() fell back to the camera, and the "locked" yaw followed your
     * head after all.
     */
    private Float      playerYaw;
    private HighwayNavigator             navigator         = null;
    private XearoHelper.WaypointData     currentXeWaypoint = null;
    private int                          lastWaypointCount = -1;
    private int       yMotionDelayTicks;
    private BlockPos  startingPos;

    // ── stuck detection ──────────────────────────────────────────────────────
    // Velocity cannot tell a rubberband apart from moving: between setbacks the client rebuilds speed, so a
    // "slow for N ticks in a row" check is reset every time a tick gets going again. What a rubberband
    // cannot fake is getting anywhere — so we measure net displacement over a window, and count the
    // setbacks themselves.
    /** Player positions over the last stuck-window ticks, oldest first. */
    private final ArrayDeque<Vec3d>   progressHistory = new ArrayDeque<>();
    /** Player ages at which a setback arrived, within the window. */
    private final ArrayDeque<Integer> setbackAges     = new ArrayDeque<>();
    /** Setbacks received on the netty thread and not yet collected by the tick. */
    private final AtomicInteger       pendingSetbacks = new AtomicInteger();
    /** Age of the last sample, to spot ticks we were not watching (a pass, a repair, a navigator transition). */
    private int lastProgressAge = Integer.MIN_VALUE;

    // ── variable pitch ───────────────────────────────────────────────────────
    /** Solved once per session, off-thread; null until ready, and the fixed pitch flies until then. */
    private static volatile BouncePitchOptimizer pitchPolicy;
    private static boolean pitchPolicySolving;
    /** Y of the ground the current hop left from — the policy works in height above it. */
    private double  bounceGroundY;
    /** True while the pitch on the wire is one we published through RotationManager. */
    private boolean publishedPitch;

    // ── fake-fly ─────────────────────────────────────────────────────────────
    /** Entity.FLAGS is the first tracked value every entity registers, so its id is always 0. */
    private static final int  FLAGS_ID    = 0;
    /** Bit 7 of Entity.FLAGS — the gliding flag. */
    private static final byte GLIDING_BIT = (byte) 0x80;

    /** Ticks fake-fly has driven, used to space deploys and repairs apart. */
    private int     fakeFlyTick;
    private int     lastDeployTick;
    private int     lastFixTick;
    /** Consecutive airborne ticks, 0 on the ground. */
    private int     airTicks;
    /** True once we have touched the ground since the last deploy, i.e. the next airborne tick is a new hop. */
    private boolean landedSinceDeploy;
    /** True on ticks tickFakeFly ran — read from the netty thread to decide whether to hold a glide clear. */
    private volatile boolean fakeFlyDriving;
    /** True while a server glide clear has been kept off the client and the pongs after it are held. */
    private volatile boolean glideClearHeld;
    private int     holdTicks;
    private final Object holdLock = new Object();
    /** The hotbar slot holding the elytra/chestplate pair we cycle, or -1 when we have not claimed one. */
    private int     fakeFlySlot = -1;
    /** The slot the player had selected before we took the hotbar over, or -1 when we have not. */
    private int     fakeFlySavedSlot = -1;
    /** True while fake-fly has stood down for an AutoEat/AutoGap meal: no swaps, no packets, chest untouched until the hand is free. */
    private boolean fakeFlyEating;

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null) return;

        // Always initialize — used by obstacle passer in both modes
        facingDirection = getDirection();
        resetStuckTracker();
        passTicks         = 0;
        passCooldown      = 0;
        paused            = false;
        repairing         = false;
        yMotionDelayTicks = 0;
        bounceGroundY     = mc.player.getY();
        publishedPitch    = false;
        if (lockPitch.get() && variablePitch.get()) pitchPolicy();
        startingPos       = startPosType.get() == StartPos.OnActivate ? BlockPos.ofFloored(VersionHelper.get().getPlayerPos()) : startPos.get();

        if (targetHeight.get() == Height.Auto) targetY.set(mc.player.getBlockY());

        fakeFlyTick        = 0;
        lastDeployTick     = -2;
        lastFixTick        = -2;
        airTicks           = 0;
        landedSinceDeploy  = true;
        fakeFlyDriving     = false;
        releaseGlideHold();
        fakeFlySlot        = -1;
        fakeFlySavedSlot   = -1;
        fakeFlyEating      = false;

        if (fakeFly.get()) {
            // Fake-fly is the opposite of toggle-elytra: the whole point is to keep the chestplate on and
            // borrow the elytra a tick at a time, so an elytra we are already wearing is in the wrong place
            // twice over. stowWornElytra puts it in the hotbar and a chestplate on in its stead.
            fakeFlySavedSlot = mc.player.getInventory().selectedSlot;
            FlightManager.stowWornElytra();
            fakeFlySlot = FlightManager.hotbarElytraSlot();
            if (fakeFlySlot == -1) {
                warning("Fake-fly needs an elytra in your hotbar — bouncing on whatever is on your chest instead.");
            }
        } else if (toggleElytra.get()) {
            if (!mc.player.getEquippedStack(EquipmentSlot.CHEST).getItem().equals(Items.ELYTRA)) {
                Modules.get().get(ChestSwap.class).swap();
            }
        }

        if (yawLock.get() == YawLock.Onactivate) playerYaw = mc.player.getYaw();  // wrapped at use, see setYaw()

        if (mode.get() == Mode.Advanced) {
            if (renderPathOnMap.get() && !FabricLoader.getInstance().isModLoaded("xaeroplus")) {
                warning("Cannot render path on map, %sXaeroPlus %srequired but not installed!", Formatting.GOLD, Formatting.YELLOW);
                renderPathOnMap.set(false);
            }

            if (showEta.get() && !FabricLoader.getInstance().isModLoaded("xaeroplus")) {
                warning("Cannot show ETA, %sXaeroPlus %srequired but not installed!", Formatting.GOLD, Formatting.YELLOW);
                showEta.set(false);
            }
            if (!XearoHelper.isLoaded()) {
                warning("AdvancedNavigation requires %sXaero%s. Install it or switch to Simple mode.", Formatting.RED, Formatting.YELLOW);
                toggle();
                return;
            }
            activateWaypoints();
        } else {
            activateSimple();
        }
    }

    @Override
    public void onDeactivate() {
        if (navigator != null) {
            navigator.cancel();
            navigator = null;
        }
        currentXeWaypoint = null;
        lastWaypointCount = -1;
        if (XearoHelper.isLoaded()) XearoHelper.get().clearLinesOnMap();
        fakeFlyDriving = false;
        releaseGlideHold();
        if (fakeFly.get()) {
            // Leave the player how fake-fly flies: chestplate on, elytra back in the hotbar. Only the hand
            // is ours to give back.
            if (fakeFlySavedSlot >= 0) InventoryManager.selectHotbarSlot(fakeFlySavedSlot);
            fakeFlySavedSlot = -1;
            fakeFlyEating    = false;
        } else if (toggleElytra.get()) Modules.get().get(ChestSwap.class).swap();
        if (PathingHelper.isPathing()) PathingHelper.cancel();
        unpress();
        playerYaw = null;
        if (publishedPitch) RotationManager.clear();
        publishedPitch = false;
    }

    private void activateSimple() {
        facingDirection = getDirection();
        resetStuckTracker();
        passTicks       = 0;
        passCooldown    = 0;
        paused          = false;
        repairing       = false;
    }

    private void activateWaypoints() {
        XearoHelper.WaypointData wp = XearoHelper.get().getOldestWaypoint(true);
        if (wp == null) {
            ChatUtils.info(Formatting.AQUA + "[2bNav] " + Formatting.WHITE + "No temp waypoints found!");
            toggle();
            return;
        }
        startNavigatingToWaypoint(wp);
    }

    private void startNavigatingToWaypoint(XearoHelper.WaypointData wp) {
        currentXeWaypoint = wp;
        double px = mc.player.getX(), pz = mc.player.getZ();
        double gx = wp.x(),           gz = wp.z();

        ChatUtils.info(Formatting.AQUA + "[2bNav] " + Formatting.WHITE + "Navigating to waypoint: " + Formatting.YELLOW + wp.name()
            + Formatting.WHITE + " (" + (int) gx + ", " + (int) gz + ")");

        HighwayRouter.Route route = HighwayRouter.compute(px, pz, gx, gz);
        if (route == null) {
            ChatUtils.info(Formatting.AQUA + "[2bNav] " + Formatting.WHITE + "No highway route found to waypoint: " + wp.name());
            toggle();
            return;
        }

        setRouteLines(route);

        HighwayNavigator.Config navConfig = new HighwayNavigator.Config(
            approachRadius.get(), arriveRadius.get(),
            alignTimeoutTicks.get(), yawToleranceDeg.get().floatValue(),
            transitionGoalDist.get(), settleTicks.get()
        );

        navigator = new HighwayNavigator(route, navConfig,
            new HighwayNavigator.BounceController() {
                @Override public void setBouncing(boolean active) { paused = !active; }
                @Override public boolean isBouncing() { return !paused; }
            },
            new HighwayNavigator.Listener() {
                @Override
                public void onStateChange(HighwayNavigator.State newState, String description) {
                    ChatUtils.info(Formatting.AQUA + "[2bNav] " + Formatting.WHITE + description);
                }

                @Override
                public void onDone() {
                    XearoHelper.get().deleteCurrentWaypoint(currentXeWaypoint);
                    currentXeWaypoint = null;

                    XearoHelper.WaypointData next = XearoHelper.get().getOldestWaypoint(true);
                    if (next == null) {
                        ChatUtils.info(Formatting.AQUA + "[2bNav] " + Formatting.WHITE + "No waypoints found, assuming destination was reached!");
                        toggle();
                        return;
                    }
                    startNavigatingToWaypoint(next);
                }

                @Override
                public void onFailed(String reason) {
                    ChatUtils.info(Formatting.AQUA + "[2bNav] " + Formatting.RED + "Navigation failed: " + reason);
                    toggle();
                }
            }
        );
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!isActive()) return;
        if (mc.player == null || mc.world == null) return;

        fakeFlyDriving = false;
        // Anything that stops us steering this tick (a pass, a repair, a meal-free pause) must not leave the
        // bounce pitch on the wire; applyPitch() publishes it again when we do steer.
        if (publishedPitch) {
            RotationManager.release(RotationManager.MOVEMENT);
            publishedPitch = false;
        }
        if (mc.player.isOnGround()) bounceGroundY = mc.player.getY();

        if (mode.get() == Mode.Advanced) {
            tickNavigate();
        } else {
            tickSimple();
        }

        // Anything that stopped fake-fly driving this tick (a pass, a repair, a meal) also ends the glide it
        // was keeping up, or the pongs would stay held with nothing left to release them.
        if (!fakeFlyDriving && (glideClearHeld || PongHold.isActive())) releaseGlideHold();
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (event.packet instanceof PlayerPositionLookS2CPacket) pendingSetbacks.incrementAndGet();
        if (!fakeFlyDriving) return;

        // A setback has to be answered straight away. Send the held pongs now (this is the netty thread,
        // before the teleport is applied) and drop the kept glide on the main thread.
        if (event.packet instanceof PlayerPositionLookS2CPacket) {
            if (glideClearHeld || PongHold.isActive()) {
                PongHold.release();
                mc.execute(this::releaseGlideHold);
            }
            return;
        }

        if (!(event.packet instanceof EntityTrackerUpdateS2CPacket packet) || fakeFlyHold.get() <= 0) return;
        ClientPlayerEntity player = mc.player;
        if (player == null || packet.id() != player.getId() || !player.isGliding()) return;

        // The server clears the gliding flag on its first entity tick after the deploy, because by then the
        // chestplate is back on. Keep the flag set in the update so the client keeps gliding, and hold the
        // pongs from here on so Grim cannot tell the client has had the clear yet.
        List<DataTracker.SerializedEntry<?>> values = packet.trackedValues();
        for (int i = 0; i < values.size(); i++) {
            DataTracker.SerializedEntry<?> entry = values.get(i);
            if (entry.id() != FLAGS_ID || !(entry.value() instanceof Byte flags)) continue;
            if ((flags & GLIDING_BIT) != 0) return;

            @SuppressWarnings("unchecked")
            TrackedDataHandler<Byte> handler = (TrackedDataHandler<Byte>) entry.handler();
            synchronized (holdLock) {
                try {
                    values.set(i, new DataTracker.SerializedEntry<>(entry.id(), handler, (byte) (flags | GLIDING_BIT)));
                } catch (UnsupportedOperationException e) {
                    return; // an unencoded (singleplayer) packet can carry an immutable list — let the clear through
                }
                holdTicks = 0;
                glideClearHeld = true;
                PongHold.begin();
            }
            return;
        }
    }

    @EventHandler
    private void onPlaySound(PlaySoundEvent event) {
        if (!fakeFlyDriving || !muteSwapSounds.get()) return;
        String path = event.sound.getId().getPath();
        if (path.startsWith("item.armor.equip_") || path.equals("item.elytra.flying")) event.cancel();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        fakeFlyDriving = false;
        glideClearHeld = false;
        holdTicks = 0;
        PongHold.reset();
    }

    private void tickNavigate() {
        // Same as tickSimple: repairing means we are not steering, so the override has to go with it —
        // handleRepair aims the pitch at the ground to throw XP, and a stale flight pitch on the packet
        // would put the bottle somewhere else entirely.
        if (repairing) { handleRepair(); return; }
        if (needsToRepair()) { repairing = true; return; }

        if (mode.get() == Mode.Advanced && renderPathOnMap.get()) tickWaypointRerender();
        if (showEta.get()) showEta();

        if (navigator == null) return;

        // Obstacle passer runs in navigate mode too, but only when not transitioning
        if (simpleObstaclePasser.get() && navigator.getState() == HighwayNavigator.State.BOUNCING) {
            handleObstaclePasser();
        }

        navigator.tick();

        if (bounceCheck()) {
            mc.player.setSprinting(true);

            // Pitch lock applies in both modes
            if (!PathingHelper.isBusy()) applyPitch();
            setPressed(mc.options.jumpKey, true);
            setPressed(mc.options.forwardKey, true);

            maintainGlide();
        }
    }

    private void tickSimple() {

        if (simpleObstaclePasser.get()) {
            handleObstaclePasser();
        }

        if (paused || PathingHelper.isBusy()) {
            stopBouncing(false);
            return;
        }

        mc.player.setSprinting(true);

        if (repairing) { handleRepair(); return; }
        if (needsToRepair()) { repairing = true; return; }

        setYaw();
        applyPitch();

        setPressed(mc.options.jumpKey, true);
        setPressed(mc.options.forwardKey, true);

        maintainGlide();
    }

    /**
     * Locks the pitch for this tick: the fixed setting on the camera, or with variable-pitch the optimal
     * pitch for where we are in the hop, published server-side only (see {@link BouncePitchOptimizer}).
     *
     * The policy is solved for vanilla gravity and jump height, so slow falling, levitation or jump boost
     * put us back on the fixed pitch until they wear off.
     */
    private void applyPitch() {
        if (!lockPitch.get()) return;
        BouncePitchOptimizer policy = variablePitch.get() ? pitchPolicy() : null;
        if (policy == null
            || mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING)
            || mc.player.hasStatusEffect(StatusEffects.LEVITATION)
            || mc.player.hasStatusEffect(StatusEffects.JUMP_BOOST)) {
            mc.player.setPitch(pitch.get().floatValue());
            return;
        }
        float p = policy.pitchFor(mc.player.getY() - bounceGroundY, mc.player.getVelocity().y, mc.player.isOnGround());
        if (RotationManager.setPitch(p, RotationManager.MOVEMENT)) publishedPitch = true;
    }

    /** The variable-pitch policy, starting its one-off solve on first use; null until it is ready. */
    private static BouncePitchOptimizer pitchPolicy() {
        if (pitchPolicy == null && !pitchPolicySolving) {
            pitchPolicySolving = true;
            Thread solver = new Thread(() -> pitchPolicy = BouncePitchOptimizer.solve(0.08, 0.42), "musheor-bounce-pitch");
            solver.setDaemon(true);
            solver.start();
        }
        return pitchPolicy;
    }

    /**
     * Keeps us in the gliding state, on a worn elytra or on a borrowed one.
     *
     * Both tick paths end here, and fake-fly gets first refusal: when it declines (nothing to borrow, or
     * we handed the elytra to the chest for a meal) we are flying on a genuinely worn elytra and the plain
     * handshake is correct.
     */
    private void maintainGlide() {
        if (fakeFly.get() && tickFakeFly()) return;
        // Stood down for a meal: stay completely silent. A START_FALL_FLYING here would ride the
        // chestplate the server refuses — and worse, any packet from us in the meal's opening window
        // can clear the use before it starts. The player simply drops; the bounce hops on when the
        // meal is over.
        if (fakeFlyEating) return;

        if (!mc.player.isGliding() && !mc.player.isOnGround()) {
            mc.player.startGliding();
            mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        }
    }

    private boolean tickFakeFly() {
        // ── yielding the hand to a meal ───────────────────────────────────────────────────
        // While AutoEat or AutoGap eats (or the player is using any item by hand) it selects a hotbar
        // slot and right-clicks — the same slot, and the same right-click, that the elytra/chestplate
        // cycle runs on. Side by side the two fight over the hand: fake-fly keeps swapping the pair back
        // under the meal, the food never gets eaten, and the eater retries forever.
        //
        // The stand-down has to be absolutely quiet — zero packets, right-clicks and selection
        // changes alike. A meal's first use packet and the server's "you are using" sync cross on the
        // wire, and anything that moves the hand or resyncs the selection in between clears the use
        // before it starts — the meal restarts from zero, forever. (The client does not predict a use
        // locally: isUsingItem() only flips when the server says so, and a held use key re-fires
        // doItemUse every few ticks until it does — so the window is real and it is exactly when a
        // stray packet hurts the most.) AutoEat gets a swap-delay head start before its first use
        // packet, but AutoGap does not — its meal is already on the wire by the tick we first see it —
        // so not even a benign selection hand-back may be sent here. While the hand is busy, fake-fly
        // sends nothing: no swaps, no deploys, no glide packets, no slot changes, and the chest stays
        // exactly as it was — the pair is untouched, the eater's own changeSlot picks the food, the
        // meal eats in peace, and the cycle picks up where it left off with nothing to undo. The
        // bounce degrades to ground-hopping for the meal's length (jump and forward stay pressed),
        // which costs no elytra durability at all.
        if (handIsBusy()) {
            if (!fakeFlyEating) {
                fakeFlyEating = true;
                MusheorSystem.debug("%sFake-fly: standing down for a meal — cycle paused, hand is yours.", Formatting.GOLD);
            }
            // Nothing else — maintainGlide() stays silent while fakeFlyEating is up.
            return false;
        }

        if (fakeFlyEating) {
            // Hand free again. The chest never changed during the meal, so there is nothing to put
            // back — the cycle simply picks up: the pair slot is re-selected below and the next deploy
            // goes out as usual.
            fakeFlyEating = false;
            MusheorSystem.debug("%sFake-fly: hand free again — resuming the cycle.", Formatting.GOLD);
        }

        if (resolveFakeFlySlot() < 0) return false; // no elytra and no chestplate to cycle — fly as-is
        InventoryManager.selectHotbarSlot(fakeFlySlot);
        fakeFlyDriving = true;
        fakeFlyTick++;

        boolean ground = mc.player.isOnGround();
        if (ground) {
            airTicks = 0;
            landedSinceDeploy = true;
        } else {
            airTicks++;
        }

        // Outside a deploy the elytra is never meant to be on. If it is (the swap back was refused, or lag
        // split the pair), the server would tick us gliding in it and spend durability — take it off.
        if (wearingElytra() && holdingChestplate() && fakeFlyTick - lastFixTick >= 2) {
            lastFixTick = fakeFlyTick;
            useHeldItem();
        }

        if (glideClearHeld) {
            holdTicks++;
            boolean nextHop = landedSinceDeploy && airTicks >= 2;
            if (nextHop || holdTicks > fakeFlyHold.get()) releaseGlideHold();
        }

        // The second airborne tick: the move packet sent on the first one already told the server we left
        // the ground, and checkGliding() refuses a player it still thinks is standing.
        if (!ground && airTicks >= 2 && !mc.player.isGliding() && fakeFlyTick - lastDeployTick >= 2) deployGlide();
        return true;
    }

    /** Elytra on, START_FALL_FLYING, chestplate back on — all ahead of this tick's movement packet. */
    private void deployGlide() {
        if (!holdingElytra() || wearingElytra()) return;
        useHeldItem();                  // right-click: elytra on, chestplate to hand
        if (!wearingElytra()) return;   // the equip was refused locally; try again next tick

        // ONLY ever sent while the elytra is actually on. The server's handler for this is
        // "if (!checkGliding()) stopGliding()" — sent in a chestplate it would end the glide instead.
        mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        mc.player.startGliding();       // also stops vanilla sending a second one from tickMovement

        useHeldItem();                  // right-click: chestplate on, elytra back to hand
        lastDeployTick = fakeFlyTick;
        landedSinceDeploy = false;
    }

    /** Lets the server's glide clear through on the client and sends the pongs held behind it. */
    private void releaseGlideHold() {
        boolean held;
        synchronized (holdLock) {
            held = glideClearHeld;
            glideClearHeld = false;
            holdTicks = 0;
            PongHold.release();
        }
        if (held && mc.player != null && mc.player.isGliding()) mc.player.stopGliding();
    }

    /**
     * Right-clicks the held item, aimed with the rotation the SERVER believes we hold.
     *
     * {@code PlayerInteractItemC2SPacket} carries a yaw and pitch and the server APPLIES them to our look.
     * Sent at the camera rotation while a module is steering, every swap would yank the server's idea of
     * where we face back to the camera — and the glide is derived from that rotation, so the server would
     * then simulate us gliding somewhere we are not. (This is visible in a Grim dump as the locked pitch
     * dropping back to the camera's for runs of ticks at a time.) Same reasoning as
     * {@code FlightManager#fireRocket}; the rotation is put on the player only for the length of the call,
     * so no frame renders it.
     */
    private void useHeldItem() {
        if (mc.interactionManager == null) return;
        float savedYaw = mc.player.getYaw(), savedPitch = mc.player.getPitch();
        mc.player.setYaw(RotationManager.yawOr(savedYaw));
        mc.player.setPitch(RotationManager.pitchOr(savedPitch));
        try {
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
        } finally {
            mc.player.setYaw(savedYaw);
            mc.player.setPitch(savedPitch);
        }
    }

    /**
     * The hotbar slot we cycle through. It holds the elytra half the time and the chestplate the other
     * half — they trade places every right-click — so a slot still holding either one is still ours.
     */
    private int resolveFakeFlySlot() {
        if (fakeFlySlot >= 0 && fakeFlySlot <= 8) {
            ItemStack held = mc.player.getInventory().getStack(fakeFlySlot);
            if (held.isOf(Items.ELYTRA) || isChestplate(held)) return fakeFlySlot;
        }
        return fakeFlySlot = FlightManager.hotbarElytraSlot();
    }

    private boolean wearingElytra()     { return mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA); }
    private boolean holdingElytra()     { return mc.player.getMainHandStack().isOf(Items.ELYTRA); }
    private boolean holdingChestplate() { return isChestplate(mc.player.getMainHandStack()); }

    /** Chest-slot armour that is not an elytra — i.e. the thing we swap the elytra out for. */
    private static boolean isChestplate(ItemStack stack) {
        if (stack.isOf(Items.ELYTRA)) return false;
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        return equippable != null && equippable.slot() == EquipmentSlot.CHEST;
    }

    /**
     * True while the player's hand is committed to a meal — fake-fly must not touch it.
     *
     * Two signals, because neither alone is enough:
     *
     *  - The AutoEat/AutoGap eating flags cover the whole meal, including the ticks between bites when
     *    the hand is momentarily free. AutoEat's flag is read raw — the same read HighwayBuilder makes —
     *    behind a null check, because a module instance replaced in the registry (replaced by name,
     *    stored by class) must not NPE the tick.
     *  - {@code isUsingItem()} is the ground truth that something is being used right now — a meal
     *    under way, whoever started it: AutoEat, AutoGap, or the player by hand. A use in progress is
     *    the one thing fake-fly's right-clicks can always break, so it stands fake-fly down on its own,
     *    even if a flag never rose.
     */
    private boolean handIsBusy() {
        AutoEat autoEat = Modules.get().get(AutoEat.class);
        if (autoEat != null && autoEat.eating) return true;
        AutoGap autoGap = Modules.get().get(AutoGap.class);
        if (autoGap != null && autoGap.isEating()) return true;
        return mc.player != null && mc.player.isUsingItem();
    }

    private void handleObstaclePasser() {
        // While a pass is running Baritone owns movement. Releasing on !isPathing() alone let us go
        // again during the path-calculation window, so we resumed pressing jump/forward and gliding
        // on top of Baritone — the player stayed in the glide pose, fought the path and never arrived.
        if (paused) {
            if (PathingHelper.isBusy() && ++passTicks < PASS_TIMEOUT_TICKS) {
                stopBouncing(false); // stay out of the way, and keep the stance normalized
                return;
            }
            endObstaclePass();
            return;
        }

        if (passCooldown > 0) { passCooldown--; return; }

        boolean yLevelWrong = mode.get() != Mode.Advanced && (VersionHelper.get().getPlayerPos().getY() < targetY.get()
            || VersionHelper.get().getPlayerPos().getY() > targetY.get() + 2);

        if (yLevelWrong || (mc.player.horizontalCollision && !mc.player.collidedSoftly)) {
            beginObstaclePass();
        } else if (!repairing && isStuck()) {  // standing still to throw XP is not being stuck
            beginObstaclePass();
        }
    }

    private void beginObstaclePass() {
        paused            = true;
        resetStuckTracker();
        passTicks         = 0;
        yMotionDelayTicks = 0;

        // Hand Baritone a walking player: inputs released and out of the elytra glide.
        stopBouncing(false);
        PathingHelper.pathTo(getForwardGoal(distance.get()));
    }

    private void endObstaclePass() {
        // Timed out with Baritone still busy — the goal is not reachable, take control back.
        if (PathingHelper.isBusy()) PathingHelper.cancel();

        paused            = false;
        resetStuckTracker();
        passTicks         = 0;
        passCooldown      = PASS_COOLDOWN_TICKS;
        yMotionDelayTicks = 0;

        // Baritone leaves us facing wherever the path ended; point back down the lane so the next
        // bounce carries on in the direction we started in.
        if (mode.get() != Mode.Advanced && facingDirection != null) {
            mc.player.setYaw(getYawFromD8(facingDirection));
        }
    }

    private void setYaw() {
        YawLock yawMode = yawLock.get();
        switch (yawMode) {
            case Snap -> {
                Direction8 direction = getDirection();
                mc.player.setYaw(getYawFromD8(direction));
            }
            case Custom -> mc.player.setYaw(yaw.get().floatValue());
            case Onactivate -> {
                if (playerYaw != null) {
                    mc.player.setYaw(getYawFromD8(fromYaw(playerYaw)));
                }
            }
        }
    }

    /**
     * Releases the bounce inputs and drops out of the glide so the player has a normal stance.
     * Re-sending START_FALL_FLYING is how the server is told to stop — it has no stop packet, and
     * the handler stops the glide whenever it cannot start one.
     */
    private void stopBouncing(boolean notifyServer) {
        unpress();
        if (mc.player == null || !mc.player.isGliding()) return;

        if (notifyServer && mc.getNetworkHandler() != null) {
            mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        }
        mc.player.stopGliding();
    }

    /**
     * True when the last stuck-window ticks got us nowhere: too many setbacks, or too little net horizontal
     * displacement. Call once per tick while bouncing; a skipped tick starts the window over, so the first
     * full window after a pass, a repair or activation is always measured from a fresh start.
     */
    private boolean isStuck() {
        if (mc.player == null) return false;
        int age = mc.player.age;
        if (age != lastProgressAge + 1) resetStuckTracker();
        lastProgressAge = age;

        int window = stuckWindow.get();
        for (int i = pendingSetbacks.getAndSet(0); i > 0; i--) setbackAges.addLast(age);
        while (!setbackAges.isEmpty() && age - setbackAges.peekFirst() >= window) setbackAges.removeFirst();
        if (setbackLimit.get() > 0 && setbackAges.size() >= setbackLimit.get()) return true;

        progressHistory.addLast(VersionHelper.get().getPlayerPos());
        if (progressHistory.size() <= window) return false; // not a full window yet
        Vec3d then = progressHistory.removeFirst();
        Vec3d now  = progressHistory.peekLast();
        double dx = now.x - then.x, dz = now.z - then.z;
        double min = stuckDistance.get();
        return dx * dx + dz * dz < min * min;
    }

    private void resetStuckTracker() {
        progressHistory.clear();
        setbackAges.clear();
        pendingSetbacks.set(0);
        lastProgressAge = Integer.MIN_VALUE;
    }

    private float getElytraDurabilityPercent() {
        var stack = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        return (1f - (float) stack.getDamage() / stack.getMaxDamage()) * 100f;
    }

    private boolean needsToRepair() {
        if (!repairElytra.get()) return false;
        if (!mc.player.getEquippedStack(EquipmentSlot.CHEST).getItem().equals(Items.ELYTRA)) return false;
        if (handIsBusy()) return false; // throwing XP bottles is the same hand fight as the elytra cycle
        return getElytraDurabilityPercent() <= elytraMinThresholdPercent.get();
    }

    private void handleRepair() {
        if (handIsBusy()) return;
        if (getElytraDurabilityPercent() >= elytraMaxThresholdPercent.get()) {
            repairing = false;
            return;
        }
        int xpSlot = InventoryManager.getSlotWithItem(Items.EXPERIENCE_BOTTLE);
        if (xpSlot == -1) {
            ChatUtils.info("%sNo experience bottles found, waiting ...", Formatting.GOLD);
            return;
        }
        if (xpSlot > 8) { InventoryManager.moveItemToHotbar(Items.EXPERIENCE_BOTTLE); return; }
        unpress();
        mc.player.getInventory().selectedSlot = xpSlot;
        mc.player.setPitch(90);
        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
    }

    private BlockPos getForwardGoal(int distance) {
        int px = mc.player.getBlockX();
        int py = targetY.get();
        int pz = mc.player.getBlockZ();

        if (mode.get() == Mode.Advanced) {
            return switch (facingDirection) {
                case NORTH      -> new BlockPos(px,            py, pz - distance);
                case SOUTH      -> new BlockPos(px,            py, pz + distance);
                case EAST       -> new BlockPos(px + distance, py, pz           );
                case WEST       -> new BlockPos(px - distance, py, pz           );
                case NORTH_EAST -> new BlockPos(px + distance, py, pz - distance);
                case NORTH_WEST -> new BlockPos(px - distance, py, pz - distance);
                case SOUTH_EAST -> new BlockPos(px + distance, py, pz + distance);
                case SOUTH_WEST -> new BlockPos(px - distance, py, pz + distance);
            };
        }

        // Simple mode: align to the lane through startingPos.
        // Cardinals lock the perpendicular axis to startingPos; diagonals project the player
        // onto the lane (NE/SW: x+z=const, NW/SE: x-z=const) then advance by distance.
        int sx = startingPos.getX();
        int sz = startingPos.getZ();
        return switch (facingDirection) {
            case NORTH      -> new BlockPos(sx,                              py, pz - distance);
            case SOUTH      -> new BlockPos(sx,                              py, pz + distance);
            case EAST       -> new BlockPos(px + distance,                   py, sz           );
            case WEST       -> new BlockPos(px - distance,                   py, sz           );
            // Derive the secondary coord from the lane invariant to guarantee exact alignment.
            // NE/SW: x+z = sx+sz. NW/SE: x-z = sx-sz.
            case NORTH_EAST -> { int gx = px + distance; yield new BlockPos(gx, py, (sx + sz) - gx); }
            case NORTH_WEST -> { int gx = px - distance; yield new BlockPos(gx, py, gx - (sx - sz)); }
            case SOUTH_EAST -> { int gx = px + distance; yield new BlockPos(gx, py, gx - (sx - sz)); }
            case SOUTH_WEST -> { int gx = px - distance; yield new BlockPos(gx, py, (sx + sz) - gx); }
        };
    }

    private void setRouteLines(HighwayRouter.Route route) {
        if (!XearoHelper.isLoaded()) return;
        List<XearoHelper.LineData> lines = new ArrayList<>();
        List<WorldUtils.Vec2d> wps = route.waypoints;
        for (int i = 0; i + 1 < wps.size(); i++) {
            lines.add(new XearoHelper.LineData(
                (int) wps.get(i).x(),   (int) wps.get(i).z(),
                (int) wps.get(i+1).x(), (int) wps.get(i+1).z()
            ));
        }
        XearoHelper.get().drawLinesOnMap(lines, 0xFF00AAFF);
    }

    private void tickWaypointRerender() {
        if (!XearoHelper.isLoaded()) return;
        List<XearoHelper.WaypointData> wps = XearoHelper.get().getWaypoints(true);
        if (wps == null) return;
        if (wps.size() == lastWaypointCount) return;
        lastWaypointCount = wps.size();

        // Sort oldest-first (same order we navigate them)
        List<XearoHelper.WaypointData> sorted = new ArrayList<>(wps);
        sorted.sort(Comparator.comparingLong(XearoHelper.WaypointData::createdAt));

        // Build combined line list through all remaining waypoints
        List<XearoHelper.LineData> allLines = new ArrayList<>();
        double fromX = mc.player.getX(), fromZ = mc.player.getZ();
        for (XearoHelper.WaypointData wp : sorted) {
            HighwayRouter.Route route = HighwayRouter.compute(fromX, fromZ, wp.x(), wp.z());
            if (route != null) {
                List<WorldUtils.Vec2d> pts = route.waypoints;
                for (int i = 0; i + 1 < pts.size(); i++) {
                    allLines.add(new XearoHelper.LineData(
                        (int) pts.get(i).x(),   (int) pts.get(i).z(),
                        (int) pts.get(i+1).x(), (int) pts.get(i+1).z()
                    ));
                }
            }
            fromX = wp.x();
            fromZ = wp.z();
        }
        XearoHelper.get().drawLinesOnMap(allLines, 0xFF00AAFF);
    }

    private void showEta() {
        if (currentXeWaypoint == null) return;

        String etaStr = XearoHelper.get().getEtaSuffix(currentXeWaypoint);
        if (etaStr == null || etaStr.isBlank()) etaStr = "...";

        mc.player.sendMessage(
            Text.literal("[2bNav] ")
                .setStyle(Style.EMPTY.withColor(Formatting.AQUA))
                .append(Text.literal("ETA ")
                    .setStyle(Style.EMPTY.withColor(Formatting.GRAY)))
                .append(Text.literal(etaStr)
                    .setStyle(Style.EMPTY.withColor(Formatting.WHITE).withBold(true))),
            true
        );
    }

    public boolean bounceCheck() {
        return this.isActive() && !paused && !repairing && !PathingHelper.isBusy();
    }

    private enum Height {
        Auto,
        Manual
    }
}
