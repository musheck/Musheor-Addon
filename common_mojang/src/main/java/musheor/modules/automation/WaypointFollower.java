// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.world.Dimension;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.XearoHelper;
import musheor.modules.features.KekFly;
import musheor.musheor;
import musheor.utils.internal.PathingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static meteordevelopment.meteorclient.utils.player.PlayerUtils.getDimension;
import static musheor.utils.PlayerUtils.setModuleSetting;

public class WaypointFollower extends Module {
    private final Minecraft mc = Minecraft.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<FlightMode> flightMode = sgGeneral.add(new EnumSetting.Builder<FlightMode>()
        .name("flight-mode")
        .description("Which type of flight mode to use")
        .defaultValue(FlightMode.RocketFly)
        .build()
    );

    private final Setting<Boolean> drawPath = sgGeneral.add(new BoolSetting.Builder()
        .name("draw-path")
        .description("Draws a path between waypoints on Xearo's map")
        .defaultValue(true)
        .visible(() -> XearoHelper.isLoaded() && flightMode.get() != FlightMode.Baritone)
        .build()
    );

    private final Setting<Integer> arrivalRadius = sgGeneral.add(new IntSetting.Builder()
        .name("arrival-radius")
        .description("XZ distance to a waypoint at which it is considered reached.")
        .defaultValue(32)
        .sliderRange(8, 256)
        .build()
    );

    private final Setting<Double> degreesPerTick = sgGeneral.add(new DoubleSetting.Builder()
        .name("degrees-per-tick")
        .description("Max yaw rotation per tick — limits how sharply the player turns toward a waypoint.")
        .defaultValue(3.0)
        .sliderRange(0.5, 20)
        .decimalPlaces(1)
        .visible(() -> flightMode.get() == FlightMode.RocketFly || flightMode.get() == FlightMode.Custom)
        .build()
    );

    public WaypointFollower() {
        super(musheor.AUTOMATION, "waypoint-follower", "Automatically follow waypoints in all dimensions using different flight modes.");
    }

    public enum FlightMode {
        Baritone,
        RocketFly,
        Custom
    }

    private XearoHelper.WaypointData currentWaypoint  = null;
    private int                      lastWaypointCount = -1;

    @Override
    public void onActivate() {
        if (mc.player == null || mc.level == null) return;

        Dimension currentDim = getDimension();
        if (flightMode.get() == FlightMode.Baritone && (currentDim == Dimension.End || currentDim == Dimension.Overworld)) {
            ChatFormatting format = currentDim == Dimension.End ? ChatFormatting.DARK_PURPLE : ChatFormatting.RED;
            setModuleSetting(WaypointFollower.class, "flight-mode", FlightMode.RocketFly);
            ChatUtils.info(ChatFormatting.GOLD + "[WaypointFollower] " + ChatFormatting.WHITE
                + "Automatically switching to RocketFly: " + format + currentDim.name()
                + ChatFormatting.WHITE + " does not support Baritone Elytra Flight.");
            toggle();
            return;
        }
    }

    @Override
    public void onDeactivate() {
        if (currentWaypoint != null) {
            PathingHelper.cancel();
            currentWaypoint = null;
        }
        if (XearoHelper.isLoaded()) XearoHelper.get().clearLinesOnMap();
        lastWaypointCount = -1;

        KekFly fly = Modules.get().get(KekFly.class);
        if (fly.isActive() && flightMode.get() == FlightMode.RocketFly) {
            fly.toggle();
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        switch (flightMode.get()) {
            case Baritone  -> tickBaritone();
            case RocketFly -> tickRocketFly();
            case Custom    -> tickCustom();
        }

        if (drawPath.get() && flightMode.get() != FlightMode.Baritone) {
            tickDrawPath();
        }
    }

    private void tickBaritone() {
        if (currentWaypoint == null) {
            currentWaypoint = XearoHelper.get().getOldestWaypoint(true);
            if (currentWaypoint == null) return;
            flyToWaypoint(currentWaypoint);
            return;
        }

        if (XearoHelper.get().distanceToWaypoint(currentWaypoint) < arrivalRadius.get()) {
            PathingHelper.cancel();
            ChatUtils.info(ChatFormatting.GREEN + "Arrived at "
                + ChatFormatting.YELLOW + currentWaypoint.name()
                + ChatFormatting.GREEN + ", moving to next...");
            XearoHelper.get().deleteCurrentWaypoint(currentWaypoint);
            currentWaypoint = null;
        }
    }

    private void tickRocketFly() {
        if (!Modules.get().get(KekFly.class).isActive()) return;
        // Pick up next waypoint
        if (currentWaypoint == null) {
            currentWaypoint = XearoHelper.get().getOldestWaypoint(true);
            if (currentWaypoint == null) return;
            ChatUtils.info(ChatFormatting.GOLD + "[WaypointFollower] "
                + ChatFormatting.WHITE + "Flying to: "
                + ChatFormatting.YELLOW + currentWaypoint.name());
        }

        // Yaw — smooth rotation toward waypoint
        float desiredYaw = yawToward(currentWaypoint);
        float diff = angleDiff(mc.player.getYRot(), desiredYaw);
        float maxRot = (float) (double) degreesPerTick.get();
        if (Math.abs(diff) <= maxRot) {
            mc.player.setYRot(desiredYaw);
        } else {
            mc.player.setYRot(mc.player.getYRot() - Math.signum(diff) * maxRot);
        }

        // Arrival
        if (XearoHelper.get().distanceToWaypoint(currentWaypoint) < arrivalRadius.get()) {
            ChatUtils.info(ChatFormatting.GOLD + "[WaypointFollower] "
                + ChatFormatting.WHITE + "Arrived at "
                + ChatFormatting.YELLOW + currentWaypoint.name()
                + ChatFormatting.WHITE + ", moving to next...");
            XearoHelper.get().deleteCurrentWaypoint(currentWaypoint);
            currentWaypoint = null;
        }
    }

    private void tickCustom() {
        // Pick up next waypoint
        if (currentWaypoint == null) {
            currentWaypoint = XearoHelper.get().getOldestWaypoint(true);
            if (currentWaypoint == null) return;
            ChatUtils.info(ChatFormatting.GOLD + "[WaypointFollower] "
                + ChatFormatting.WHITE + "Flying to: "
                + ChatFormatting.YELLOW + currentWaypoint.name());
        }

        // Yaw — smooth rotation toward waypoint
        float desiredYaw = yawToward(currentWaypoint);
        float diff = angleDiff(mc.player.getYRot(), desiredYaw);
        float maxRot = (float) (double) degreesPerTick.get();
        if (Math.abs(diff) <= maxRot) {
            mc.player.setYRot(desiredYaw);
        } else {
            mc.player.setYRot(mc.player.getYRot() - Math.signum(diff) * maxRot);
        }

        // Arrival
        if (XearoHelper.get().distanceToWaypoint(currentWaypoint) < arrivalRadius.get()) {
            ChatUtils.info(ChatFormatting.GOLD + "[WaypointFollower] "
                + ChatFormatting.WHITE + "Arrived at "
                + ChatFormatting.YELLOW + currentWaypoint.name()
                + ChatFormatting.WHITE + ", moving to next...");
            XearoHelper.get().deleteCurrentWaypoint(currentWaypoint);
            currentWaypoint = null;
        }
    }

    private void tickDrawPath() {
        if (!XearoHelper.isLoaded()) return;
        List<XearoHelper.WaypointData> wps = XearoHelper.get().getWaypoints(true);
        if (wps == null) return;
        if (wps.size() == lastWaypointCount) return;
        lastWaypointCount = wps.size();

        if (wps.isEmpty()) {
            XearoHelper.get().clearLinesOnMap();
            return;
        }

        List<XearoHelper.WaypointData> sorted = new ArrayList<>(wps);
        sorted.sort(Comparator.comparingLong(XearoHelper.WaypointData::createdAt));

        List<XearoHelper.LineData> lines = new ArrayList<>();
        double fromX = mc.player.getX();
        double fromZ = mc.player.getZ();
        for (XearoHelper.WaypointData wp : sorted) {
            lines.add(new XearoHelper.LineData((int) fromX, (int) fromZ, wp.x(), wp.z()));
            fromX = wp.x();
            fromZ = wp.z();
        }
        XearoHelper.get().drawLinesOnMap(lines, 0xFF00AAFF);
    }

    private void flyToWaypoint(XearoHelper.WaypointData wp) {
        ChatUtils.info(ChatFormatting.GOLD + "[WaypointFollower] "
            + ChatFormatting.WHITE + "Flying to next waypoint: "
            + ChatFormatting.GRAY + wp.name());
        PathingHelper.flyToXZ(wp.x(), wp.z());
    }

    /** Minecraft yaw toward world point (x, z) from player position. */
    private float yawToward(XearoHelper.WaypointData wp) {
        double dx = wp.x() - mc.player.getX();
        double dz = wp.z() - mc.player.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Signed angular difference in [-180, 180]. */
    private float angleDiff(float a, float b) {
        float d = (a - b) % 360f;
        if (d >  180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }
}
