// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import javassist.bytecode.annotation.NoSuchClassError;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.waypoint.WaypointColor;
import xaero.hud.minimap.waypoint.set.WaypointSet;
import xaero.hud.minimap.world.MinimapWorld;
import xaeroplus.Globals;
import xaeroplus.feature.render.DrawFeatureFactory;
import xaeroplus.feature.render.line.Line;
import xaeroplus.feature.waypoint.eta.WaypointEtaManager;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;

/**
 * Xaero-backed implementation of {@link XearoHelper}.
 * This class is only instantiated via reflection when xaerominimap is confirmed present at runtime,
 * so all Xaero imports here are safe.
 */
public class XearoHelperImpl implements XearoHelper {

    private static final MinecraftClient mc = MinecraftClient.getInstance();

    // WaypointEtaManager tracks ETA by object identity, so we cache the last Waypoint per WaypointData.
    private WaypointData lastEtaData     = null;
    private Waypoint     lastEtaWaypoint = null;

    // ── Internal helpers ────────────────────────────────────────────────────

    private WaypointSet currentSet() {
        MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
        if (session == null) return null;
        MinimapWorld world = session.getWorldManager().getCurrentWorld();
        if (world == null) return null;
        return world.getCurrentWaypointSet();
    }

    private void refresh() {
        if (mc.player == null || mc.world == null) return;
        xaero.map.mods.SupportMods.xaeroMinimap.requestWaypointsRefresh();
    }

    private static WaypointData wrap(Waypoint wp) {
        return new WaypointData(wp.getX(), wp.getY(), wp.getZ(), wp.getName(), wp.isTemporary(), wp.getCreatedAt());
    }

    private static WaypointColor xaeroColor(WaypointColorHint hint) {
        return switch (hint) {
            case WHITE -> WaypointColor.WHITE;
            case RED   -> WaypointColor.RED;
            case GOLD  -> WaypointColor.GOLD;
            case BLUE  -> WaypointColor.BLUE;
        };
    }

    // ── Waypoint queries ────────────────────────────────────────────────────

    @Override
    public List<WaypointData> getWaypoints(boolean tempOnly) {
        WaypointSet set = currentSet();
        if (set == null) return List.of();
        @SuppressWarnings("unchecked")
        List<Waypoint> list = (List<Waypoint>) set.getWaypoints();
        List<Waypoint> filtered = tempOnly ? list.stream().filter(Waypoint::isTemporary).toList() : list;
        return filtered.stream().map(XearoHelperImpl::wrap).toList();
    }

    @Override
    public WaypointData getOldestWaypoint(boolean tempOnly) {
        return getWaypoints(tempOnly).stream()
            .min(Comparator.comparingLong(WaypointData::createdAt))
            .orElse(null);
    }

    // ── Waypoint set management ─────────────────────────────────────────────

    @Override
    public Object getCurrentWaypointSetHandle() {
        return currentSet();
    }

    @Override
    public void setWaypointSet(String name) {
        MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
        if (session == null) return;
        MinimapWorld world = session.getWorldManager().getCurrentWorld();
        if (world == null) return;
        if (world.getWaypointSet(name) == null) world.addWaypointSet(name);
        world.setCurrentWaypointSetId(name);
    }

    @Override
    public void restoreWaypointSet(Object handle) {
        if (handle == null) return;
        WaypointSet set = (WaypointSet) handle;
        MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
        if (session == null) return;
        MinimapWorld world = session.getWorldManager().getCurrentWorld();
        if (world == null) return;
        world.setCurrentWaypointSetId(set.getName());
    }

    // ── Waypoint mutations ──────────────────────────────────────────────────

    @Override
    public void addWaypointToCurrent(String name, String initial, Vec3d pos, WaypointColorHint colorHint) {
        addWaypointToCurrent(name, initial, pos, colorHint, false);
    }

    @Override
    public void addWaypointToCurrent(String name, String initial, Vec3d pos, WaypointColorHint colorHint, boolean temporary) {
        WaypointSet set = currentSet();
        if (set == null) return;
        Waypoint waypoint = new Waypoint((int) pos.x, (int) pos.y, (int) pos.z, name, initial, xaeroColor(colorHint));
        waypoint.setTemporary(temporary);
        set.add(waypoint);
        refresh();
    }

    @Override
    public void deleteCurrentWaypoint(WaypointData data) {
        WaypointSet set = currentSet();
        if (set == null) return;
        @SuppressWarnings("unchecked")
        List<Waypoint> list = (List<Waypoint>) set.getWaypoints();
        list.stream()
            .filter(wp -> wp.getX() == data.x() && wp.getZ() == data.z() && wp.getCreatedAt() == data.createdAt())
            .findFirst()
            .ifPresent(wp -> {
                set.remove(wp);
                refresh();
            });
    }

    @Override
    public void deleteAllTempWaypoints() {
        WaypointSet set = currentSet();
        if (set == null) return;
        List<Waypoint> list = (List<Waypoint>) set.getWaypoints();
        list.removeIf(Waypoint::isTemporary);
        refresh();
    }

    @Override
    public void updateWaypointSettings() {
        refresh();
    }

    // ── Map rendering (XaeroPlus) ───────────────────────────────────────────

    @Override
    public void drawLinesOnMap(List<LineData> lines, int color) {
        drawLinesOnMap("Path", lines, color);
    }

    @Override
    public void drawLinesOnMap(String key, List<LineData> lines, int color) {
        if (!FabricLoader.getInstance().isModLoaded("xaeroplus")) return;
        List<Line> xaeroLines = lines.stream()
            .map(l -> new Line(l.x1(), l.z1(), l.x2(), l.z2()))
            .toList();
        Globals.drawManager.registry().unregister(key);
        Globals.drawManager.registry().register(
            DrawFeatureFactory.lines(key, (cx, cz, zoom, dim) -> xaeroLines, () -> color, () -> 1.0f, 50)
        );
    }

    @Override
    public void clearLinesOnMap() {
        clearLinesOnMap("Path");
    }

    @Override
    public void clearLinesOnMap(String key) {
        if (!FabricLoader.getInstance().isModLoaded("xaeroplus")) return;
        try { Globals.drawManager.registry().unregister(key); }
        catch (RuntimeException ignored) {}
    }

    // ── Distance ─────────────────────────────────────────────────────────────

    @Override
    public double distanceToWaypoint(WaypointData waypoint) {
        if (mc.player == null) return Double.MAX_VALUE;
        double dx = mc.player.getX() - waypoint.x();
        double dz = mc.player.getZ() - waypoint.z();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ── ETA (XaeroPlus) ──────────────────────────────────────────────────────

    @Override
    public String getEtaSuffix(WaypointData waypoint) {
        if (!FabricLoader.getInstance().isModLoaded("xaeroplus")) return null;
        if (!waypoint.equals(lastEtaData)) {
            lastEtaData     = waypoint;
            lastEtaWaypoint = new Waypoint(waypoint.x(), waypoint.y(), waypoint.z(), waypoint.name(), "W", WaypointColor.WHITE);
        }
        return WaypointEtaManager.INSTANCE.getEtaTextSuffix(lastEtaWaypoint);
    }
}
