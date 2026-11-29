// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * Optional dependency interface for Xaero's Minimap and XaeroPlus.
 * Loaded only when xaerominimap is present at runtime.
 * All callers must guard with {@link #isLoaded()} before calling {@link #get()}.
 */
public interface XearoHelper {

    /** Plain-Java representation of a Xaero waypoint. */
    record WaypointData(int x, int y, int z, String name, boolean temporary, long createdAt) {}

    /** Plain-Java representation of a line segment drawn on the minimap/worldmap. */
    record LineData(int x1, int z1, int x2, int z2) {}

    /** Color hints that map to Xaero's WaypointColor enum inside the implementation. */
    enum WaypointColorHint { WHITE, RED, GOLD, BLUE }

    // ── Waypoint queries ────────────────────────────────────────────────────

    List<WaypointData> getWaypoints(boolean tempOnly);

    WaypointData getOldestWaypoint(boolean tempOnly);

    // ── Waypoint set management ─────────────────────────────────────────────

    /** Returns an opaque handle to the current waypoint set for later restoration. */
    Object getCurrentWaypointSetHandle();

    void setWaypointSet(String name);

    /** Restores a previously saved waypoint set handle obtained from {@link #getCurrentWaypointSetHandle()}. */
    void restoreWaypointSet(Object handle);

    // ── Waypoint mutations ──────────────────────────────────────────────────

    void addWaypointToCurrent(String name, String initial, Vec3d pos, WaypointColorHint color);

    void addWaypointToCurrent(String name, String initial, Vec3d pos, WaypointColorHint color, boolean temporary);

    /** Deletes the waypoint from the current set that matches the given data by coordinates and creation time. */
    void deleteCurrentWaypoint(WaypointData waypoint);

    void deleteAllTempWaypoints();

    void updateWaypointSettings();

    // ── Map rendering (XaeroPlus) ───────────────────────────────────────────

    void drawLinesOnMap(List<LineData> lines, int color);

    void drawLinesOnMap(String key, List<LineData> lines, int color);

    void clearLinesOnMap();

    void clearLinesOnMap(String key);

    // ── Distance ─────────────────────────────────────────────────────────────

    double distanceToWaypoint(WaypointData waypoint);

    // ── ETA (XaeroPlus) ──────────────────────────────────────────────────────

    String getEtaSuffix(WaypointData waypoint);

    // ── Static access ─────────────────────────────────────────────────────────

    static boolean isLoaded() {
        return XearoHelperHolder.INSTANCE != null;
    }

    static XearoHelper get() {
        return XearoHelperHolder.INSTANCE;
    }

    static void setInstance(XearoHelper instance) {
        XearoHelperHolder.INSTANCE = instance;
    }

    class XearoHelperHolder {
        static XearoHelper INSTANCE = null;
    }
}
