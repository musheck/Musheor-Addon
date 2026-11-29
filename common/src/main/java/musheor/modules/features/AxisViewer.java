// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.util.math.Vec3d;

import java.util.List;

import static musheor.modules.automation.highway.HighwayNetwork.getDiamondDistances;
import static musheor.modules.automation.highway.HighwayNetwork.getRingDistances;

public class AxisViewer extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgOverworld = settings.createGroup("Overworld");
    private final SettingGroup sgNether = settings.createGroup("Nether");
    private final SettingGroup sgEnd = settings.createGroup("End");

    private final Setting<Integer> renderRange = sgGeneral.add(new IntSetting.Builder()
        .name("render-range")
        .description("How far the lines should extend from the player.")
        .defaultValue(128)
        .min(8)
        .sliderMax(256)
        .build()
    );

    private final Setting<Boolean> renderRingRoads = sgGeneral.add(new BoolSetting.Builder()
        .name("render-ring-roads")
        .description("Display square ring roads at specific intervals.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> renderDiamondHighways = sgGeneral.add(new BoolSetting.Builder()
        .name("render-diamond-highways")
        .description("Display diamond-shaped highways connecting cardinals.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> renderGrid = sgGeneral.add(new BoolSetting.Builder()
        .name("render-grid")
        .description("Display grid highways every 5000 blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<AxisType> overworldAxisTypes = sgOverworld.add(new EnumSetting.Builder<AxisType>()
        .name("render")
        .description("Which axes to display.")
        .defaultValue(AxisType.None)
        .build()
    );

    private final Setting<Integer> overworldY = sgOverworld.add(new IntSetting.Builder()
        .name("height")
        .defaultValue(63)
        .sliderMin(-64)
        .sliderMax(319)
        .visible(() -> overworldAxisTypes.get() != AxisType.None)
        .build()
    );

    private final Setting<SettingColor> overworldColor = sgOverworld.add(new ColorSetting.Builder()
        .name("color")
        .description("The line color.")
        .defaultValue(new SettingColor(25, 25, 225, 255))
        .visible(() -> overworldAxisTypes.get() != AxisType.None)
        .build()
    );

    private final Setting<AxisType> netherAxisTypes = sgNether.add(new EnumSetting.Builder<AxisType>()
        .name("render")
        .description("Which axes to display.")
        .defaultValue(AxisType.Both)
        .build()
    );

    private final Setting<Integer> netherY = sgNether.add(new IntSetting.Builder()
        .name("height")
        .defaultValue(120)
        .sliderMin(0)
        .sliderMax(255)
        .visible(() -> netherAxisTypes.get() != AxisType.None)
        .build()
    );

    private final Setting<SettingColor> netherColor = sgNether.add(new ColorSetting.Builder()
        .name("color")
        .description("The line color.")
        .defaultValue(new SettingColor(225, 25, 25, 255))
        .visible(() -> netherAxisTypes.get() != AxisType.None)
        .build()
    );

    private final Setting<AxisType> endAxisTypes = sgEnd.add(new EnumSetting.Builder<AxisType>()
        .name("render")
        .description("Which axes to display.")
        .defaultValue(AxisType.None)
        .build()
    );

    private final Setting<Integer> endY = sgEnd.add(new IntSetting.Builder()
        .name("height")
        .defaultValue(64)
        .sliderMin(0)
        .sliderMax(255)
        .visible(() -> endAxisTypes.get() != AxisType.None)
        .build()
    );

    private final Setting<SettingColor> endColor = sgEnd.add(new ColorSetting.Builder()
        .name("color")
        .description("The line color.")
        .defaultValue(new SettingColor(225, 25, 25, 255))
        .visible(() -> endAxisTypes.get() != AxisType.None)
        .build()
    );

    public AxisViewer() {
        super(musheor.MAIN, "axis-viewer", "Render highway axis'.");
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.options.hudHidden || mc.player == null || mc.world == null) return;

        AxisType axisType;
        int y;
        Color lineColor;

        switch (PlayerUtils.getDimension()) {
            case Overworld -> {
                axisType = overworldAxisTypes.get();
                y = overworldY.get();
                lineColor = overworldColor.get();
            }
            case Nether -> {
                axisType = netherAxisTypes.get();
                y = netherY.get();
                lineColor = netherColor.get();
            }
            case End -> {
                axisType = endAxisTypes.get();
                y = endY.get();
                lineColor = endColor.get();
            }
            default -> throw new IllegalStateException("Unexpected value: " + PlayerUtils.getDimension());
        }

        if (axisType == AxisType.None) return;

        double renderY = y;
        double range = renderRange.get();
        double rangeSq = range * range;
        double px = mc.player.getX();
        double pz = mc.player.getZ();

        // --- Cardinals ---
        if (axisType.cardinals()) {
            double distToLineSqX = pz * pz; // Distance from player to the line Z=0
            if (distToLineSqX < rangeSq) {
                double offset = Math.sqrt(rangeSq - distToLineSqX);
                drawLine(event, new Vec3d(px - offset, renderY, 0), new Vec3d(px + offset, renderY, 0), lineColor);
            }

            double distToLineSqZ = px * px; // Distance from player to the line X=0
            if (distToLineSqZ < rangeSq) {
                double offset = Math.sqrt(rangeSq - distToLineSqZ);
                drawLine(event, new Vec3d(0, renderY, pz - offset), new Vec3d(0, renderY, pz + offset), lineColor);
            }
        }

        // --- Diagonals ---
        if (axisType.diagonals()) {
            renderDiagonal(event, px, pz, renderY, range, true, lineColor);
            renderDiagonal(event, px, pz, renderY, range, false, lineColor);
        }

        // --- Ring Roads ---
        if (renderRingRoads.get()) {
            for (double dist : getRingDistances()) {
                drawRingRoadSegment(event, px, pz, -dist, true, renderY, range, lineColor);
                drawRingRoadSegment(event, px, pz, dist, true, renderY, range, lineColor);
                drawRingRoadSegment(event, px, pz, -dist, false, renderY, range, lineColor);
                drawRingRoadSegment(event, px, pz, dist, false, renderY, range, lineColor);
            }
        }

        // --- Grid Highways ---
        if (renderGrid.get()) {
            drawGridSegment(event, px, pz, renderY, range, lineColor);
        }

        // --- Diamond Highways ---
        if (renderDiamondHighways.get()) {
            for (double dist : getDiamondDistances()) {
                drawDiamondSegment(event, px, pz, dist, true, true, renderY, range, lineColor);
                drawDiamondSegment(event, px, pz, -dist, false, false, renderY, range, lineColor);
                drawDiamondSegment(event, px, pz, -dist, true, false, renderY, range, lineColor);
                drawDiamondSegment(event, px, pz, dist, false, true, renderY, range, lineColor);
            }
        }
    }

    private void renderDiagonal(Render3DEvent event, double px, double pz, double y, double range, boolean isPositive, Color color) {
        double cx = isPositive ? (px + pz) / 2.0 : (px - pz) / 2.0;
        double cz = isPositive ? cx : -cx;

        double dx = px - cx;
        double dz = pz - cz;
        double distToLineSq = dx * dx + dz * dz;

        if (distToLineSq < range * range) {
            // Calculate half-length of the visible chord within the sphere
            double halfChord = Math.sqrt(range * range - distToLineSq);
            // Since diagonals are 45 degrees, the X and Z offsets are halfChord / sqrt(2)
            double spread = halfChord / Math.sqrt(2.0);

            drawLine(event,
                new Vec3d(cx - spread, y, cz - (isPositive ? spread : -spread)),
                new Vec3d(cx + spread, y, cz + (isPositive ? spread : -spread)),
                color);
        }
    }

    private void drawGridSegment(Render3DEvent event, double px, double pz, double y, double range, Color color) {
        double rangeSq = range * range;

        // Grid lines every 5000 blocks, centered on .5 (3-wide highway center)
        // From -50000.5 to 50000.5 in both axes
        for (int i = 1; i <= 10; i++) {
            double coord = i * 5000.0 + 0.5;

            for (double c : new double[]{coord, -coord}) {
                // Horizontal line (constant Z = c, running along X)
                double distZSq = (pz - c) * (pz - c);
                if (distZSq < rangeSq) {
                    double offset = Math.sqrt(rangeSq - distZSq);
                    double startX = Math.max(-50000.5, px - offset);
                    double endX = Math.min(50000.5, px + offset);
                    if (startX < endX) {
                        drawLine(event, new Vec3d(startX, y, c), new Vec3d(endX, y, c), color);
                    }
                }

                // Vertical line (constant X = c, running along Z)
                double distXSq = (px - c) * (px - c);
                if (distXSq < rangeSq) {
                    double offset = Math.sqrt(rangeSq - distXSq);
                    double startZ = Math.max(-50000.5, pz - offset);
                    double endZ = Math.min(50000.5, pz + offset);
                    if (startZ < endZ) {
                        drawLine(event, new Vec3d(c, y, startZ), new Vec3d(c, y, endZ), color);
                    }
                }
            }
        }
    }

    private void drawRingRoadSegment(Render3DEvent event, double px, double pz, double coord, boolean isHorizontal, double y, double range, Color color) {
        double distToLineSq = isHorizontal ? Math.pow(pz - coord, 2) : Math.pow(px - coord, 2);

        if (distToLineSq < range * range) {
            double offset = Math.sqrt(range * range - distToLineSq);
            double limit = Math.abs(coord);

            if (isHorizontal) {
                double startX = Math.max(-limit, px - offset);
                double endX = Math.min(limit, px + offset);
                if (startX < endX) drawLine(event, new Vec3d(startX, y, coord), new Vec3d(endX, y, coord), color);
            } else {
                double startZ = Math.max(-limit, pz - offset);
                double endZ = Math.min(limit, pz + offset);
                if (startZ < endZ) drawLine(event, new Vec3d(coord, y, startZ), new Vec3d(coord, y, endZ), color);
            }
        }
    }

    private void drawDiamondSegment(Render3DEvent event, double px, double pz, double K, boolean isSum, boolean xMustBePositive, double y, double range, Color color) {
        // Line Equations:
        // if isSum:   x + z = K
        // if !isSum:  x - z = K

        // 1. Find the closest point (cx, cz) on the infinite line to the player (px, pz)
        double cx = isSum ? (px - pz + K) / 2.0 : (px + pz + K) / 2.0;
        double cz = isSum ? (pz - px + K) / 2.0 : (pz + px - K) / 2.0;

        double dx = px - cx;
        double dz = pz - cz;
        double distSq = dx * dx + dz * dz;

        if (distSq < range * range) {
            // 2. Calculate the half-length of the chord visible within the spherical radius
            double halfChord = Math.sqrt(range * range - distSq);
            double spread = halfChord / Math.sqrt(2.0);

            // 3. Define the two endpoints on the infinite line
            double x1 = cx - spread;
            double z1 = isSum ? K - x1 : x1 - K;
            double x2 = cx + spread;
            double z2 = isSum ? K - x2 : x2 - K;

            // 4. Clamp the endpoints to the specific quadrant segment
            // A diamond segment of distance |K| only exists between x=0 and x=K (if K > 0) or x=K and x=0 (if K < 0)
            double lowerX = xMustBePositive ? 0 : -Math.abs(K);
            double upperX = xMustBePositive ? Math.abs(K) : 0;

            // Apply X clamping
            double finalX1 = Math.max(lowerX, Math.min(upperX, x1));
            double finalX2 = Math.max(lowerX, Math.min(upperX, x2));

            // Recalculate Z based on clamped X to maintain the 45-degree angle
            double finalZ1 = isSum ? K - finalX1 : finalX1 - K;
            double finalZ2 = isSum ? K - finalX2 : finalX2 - K;

            // 5. Final validation: Ensure the segment has length and is actually visible
            if (Math.abs(finalX1 - finalX2) > 0.01) {
                drawLine(event, new Vec3d(finalX1, y, finalZ1), new Vec3d(finalX2, y, finalZ2), color);
            }
        }
    }

    private void drawLine(Render3DEvent event, Vec3d start, Vec3d end, Color color) {
        event.renderer.line(start.getX(), start.getY(), start.getZ(),
            end.getX(), end.getY(), end.getZ(), color);
    }

    public enum AxisType {
        Both,
        Cardinals,
        Diagonals,
        None;

        boolean cardinals() {
            return this == Both || this == Cardinals;
        }

        boolean diagonals() {
            return this == Both || this == Diagonals;
        }
    }
}
