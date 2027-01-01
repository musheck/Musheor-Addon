// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.internal;

import musheor.modules.automation.HighwayBuilder;
import musheor.utils.WorldUtils.Direction8;
import musheor.utils.system.MusheorSystem;
import net.minecraft.core.BlockPos;

import static musheor.modules.automation.highway.HighwayNetwork.getDiamondDistances;
import static musheor.modules.automation.highway.HighwayNetwork.getRingDistances;
import static musheor.utils.WorldUtils.Direction8;
import static musheor.utils.WorldUtils.Direction8.*;

/**
 * Detects which 2b2t nether highway the player is currently standing on.
 * Highway definitions mirror netherhighways.org and the AxisViewer module geometry.
 *
 * Standard pavement widths are stored in MusheorSystem → Highways and default to:
 *   Cardinal / Ring  → 4 blocks
 *   Diagonal / Diamond → 9 blocks
 *   Grid             → 3 blocks
 */
public class HighwayDetector {
    private static final int GRID_STEP   = 5000;
    private static final int GRID_EXTENT = 50000;

    // Max perpendicular distance from an axis to still be considered "on" that highway
    private static final double CARDINAL_THRESHOLD = 8.0;
    // For diagonals, |x+z - K| maps to perp_dist = value/sqrt(2), so threshold * sqrt(2)
    private static final double DIAGONAL_THRESHOLD = CARDINAL_THRESHOLD * Math.sqrt(2);

    public enum HighwayCategory { CARDINAL, RING, DIAGONAL, DIAMOND, GRID }

    public static class DetectedHighway {
        public final String id;
        public final String label;
        public final HighwayCategory category;
        public final HighwayBuilder.HighwayType type;
        public final Direction8 direction;
        public final int width;
        /** For cardinal: axis integer coord on the perp axis. For diagonal: K value (x+z or x-z). */
        public final double axisValue;
        /** Sub-block alignment coordinates — snap player to these. */
        public final double alignX;
        public final double alignZ;
        /** Integer start anchors for BlockPositions lane-pinning. */
        public final int startX;
        public final int startZ;

        public DetectedHighway(String id, String label, HighwayCategory category,
                               HighwayBuilder.HighwayType type, Direction8 direction,
                               int width, double axisValue, double alignX, double alignZ,
                               int startX, int startZ) {
            this.id        = id;
            this.label     = label;
            this.category  = category;
            this.type      = type;
            this.direction = direction;
            this.width     = width;
            this.axisValue = axisValue;
            this.alignX    = alignX;
            this.alignZ    = alignZ;
            this.startX    = startX;
            this.startZ    = startZ;
        }
    }

    /**
     * Detect the highway at (px, pz, py) facing dir.
     * Returns null if no highway is found within threshold.
     */
    public static DetectedHighway detect(int px, int pz, int py, Direction8 dir) {
        if (isCardinalFacing(dir)) return detectCardinal(px, pz, py, dir);
        else                       return detectDiagonal(px, pz, py, dir);
    }

    private static boolean isCardinalFacing(Direction8 dir) {
        return dir == NORTH || dir == SOUTH || dir == EAST || dir == WEST;
    }

    // -----------------------------------------------------------------------
    // Cardinal detection
    // -----------------------------------------------------------------------

    private static DetectedHighway detectCardinal(int px, int pz, int py, Direction8 dir) {
        boolean travelX   = (dir == EAST || dir == WEST);
        int     perpCoord = travelX ? pz : px;

        double bestDist  = CARDINAL_THRESHOLD;
        String bestId    = null;
        String bestLabel = null;
        HighwayCategory bestCat = null;
        double bestAxis  = 0;

        // 1. Main cardinal axes at coord = 0
        double d = Math.abs(perpCoord);
        if (d < bestDist) {
            bestDist  = d;
            bestId    = travelX ? (dir == EAST ? "+X" : "-X") : (dir == SOUTH ? "+Z" : "-Z");
            bestLabel = travelX ? (dir == EAST ? "+X (East)" : "-X (West)") : (dir == SOUTH ? "+Z (South)" : "-Z (North)");
            bestCat   = HighwayCategory.CARDINAL;
            bestAxis  = 0;
        }

        // 2. Ring roads at ±dist (square, so the parallel coord must be within ±dist)
        for (double dist : getRingDistances()) {
            for (double candidate : new double[]{dist, -dist}) {
                d = Math.abs(perpCoord - candidate);
                if (d < bestDist) {
                    int parallelCoord = travelX ? px : pz;
                    if (Math.abs(parallelCoord) <= dist + CARDINAL_THRESHOLD) {
                        bestDist  = d;
                        bestId    = "ring_" + longStr(dist);
                        bestLabel = fmtDist(dist) + " Ring";
                        bestCat   = HighwayCategory.RING;
                        bestAxis  = candidate;
                    }
                }
            }
        }

        // 3. Grid roads at ±n*GRID_STEP (bounded within ±GRID_EXTENT)
        // The AxisViewer renders grid center lines at n*5000 + 0.5 (center of block n*5000).
        // floor(n*5000 + 0.5) = n*5000 for positive coords.
        // floor(-(n*5000 + 0.5)) = -(n*5000 + 1) for negative coords.
        for (int n = 1; n * GRID_STEP <= GRID_EXTENT; n++) {
            int pCoord =   n * GRID_STEP;       // positive center block: 5000, 10000, …
            int nCoord = -(n * GRID_STEP + 1);  // negative center block: -5001, -10001, …
            for (double candidate : new double[]{pCoord, nCoord}) {
                d = Math.abs(perpCoord - candidate);
                if (d < bestDist) {
                    int parallelCoord = travelX ? px : pz;
                    if (Math.abs(parallelCoord) <= GRID_EXTENT + CARDINAL_THRESHOLD) {
                        bestDist  = d;
                        long cLong = (long)(n * GRID_STEP) * (candidate > 0 ? 1 : -1);
                        bestId    = (travelX ? "grid_ns_" : "grid_ew_") + cLong;
                        bestLabel = (candidate > 0 ? "+" : "-") + fmtDist(n * GRID_STEP)
                                    + (travelX ? " N/S Grid" : " E/W Grid");
                        bestCat   = HighwayCategory.GRID;
                        bestAxis  = candidate;
                    }
                }
            }
        }

        if (bestId == null) return null;

        int    width  = widthFor(bestCat);
        // bestAxis is the integer block index; +0.5 gives the sub-block center coordinate
        // that alignPlayerOnCardinal should steer toward so the player is truly centered.

        double alignX, alignZ;
        int    startX, startZ;
        // For even-width highways the j loop over [-leftBound, rightBound] is asymmetric
        // (leftBound = rightBound+1).  When sideSign flips for WEST/SOUTH, the entire
        // lane shifts by 1 block unless we pre-compensate the anchor.
        boolean isEvenWidth = (width % 2 == 0);
        if (travelX) {
            alignX = px;
            alignZ = isEvenWidth ? bestAxis : bestAxis + 0.5;
            startX = px;
            startZ = (isEvenWidth && dir == WEST) ? (int) bestAxis - 1 : (int) bestAxis;
        } else {
            alignX = isEvenWidth ? bestAxis : bestAxis + 0.5;
            alignZ = pz;
            startX = (isEvenWidth && dir == SOUTH) ? (int) bestAxis - 1 : (int) bestAxis;
            startZ = pz;
        }

        return new DetectedHighway(bestId, bestLabel, bestCat,
            HighwayBuilder.HighwayType.Cardinal, dir,
            width, bestAxis, alignX, alignZ, startX, startZ);
    }

    // -----------------------------------------------------------------------
    // Diagonal detection
    // -----------------------------------------------------------------------

    private static DetectedHighway detectDiagonal(int px, int pz, int py, Direction8 dir) {
        boolean isNESW = (dir == NORTH_EAST || dir == SOUTH_WEST);
        // Invariant along this diagonal axis: x+z=K (NE-SW) or x-z=K (NW-SE)
        double diagVal = isNESW ? (px + pz) : (px - pz);

        double bestDist  = DIAGONAL_THRESHOLD;
        String bestId    = null;
        String bestLabel = null;
        HighwayCategory bestCat = null;
        double bestK     = 0;

        // 1. Main diagonals at K = 0
        double d = Math.abs(diagVal);
        if (d < bestDist) {
            bestDist  = d;
            bestId    = isNESW ? (dir == NORTH_EAST ? "NE" : "SW") : (dir == NORTH_WEST ? "NW" : "SE");
            bestLabel = isNESW ? (dir == NORTH_EAST ? "NE Diagonal" : "SW Diagonal")
                               : (dir == NORTH_WEST ? "NW Diagonal" : "SE Diagonal");
            bestCat   = HighwayCategory.DIAGONAL;
            bestK     = 0;
        }

        // 2. Diamond highways — each leg is a diagonal at K = ±dist
        for (double dist : getDiamondDistances()) {
            for (double candidate : new double[]{dist, -dist}) {
                d = Math.abs(diagVal - candidate);
                if (d < bestDist) {
                    bestDist  = d;
                    bestId    = "diamond_" + longStr(dist);
                    bestLabel = fmtDist(dist) + " Diamond";
                    bestCat   = HighwayCategory.DIAMOND;
                    bestK     = candidate;
                }
            }
        }

        if (bestId == null) return null;

        int width = widthFor(bestCat);

        // Block-centerline K. The AxisViewer render line sits at world coordinate x+z=K
        // (NE-SW) or x-z=K (NW-SE). A block at integer (x,z) has its center at
        // (x+0.5, z+0.5). For NE-SW the two +0.5 terms add +1 to x+z, so the block whose
        // CENTER lies on the render line has block-sum K-1 — meaning the u=0 lane (block-sum
        // K) is paved one block SE of the rendered diamond. For NW-SE the +0.5 terms cancel
        // in x-z, so block-diff K is already centered. Shift NE-SW by -1 so pavement and
        // alignment center on the rendered line instead of one block toward SE.
        int blockK = isNESW ? (int) bestK - 1 : (int) bestK;

        // Alignment: closest point on the block-centerline to (px, pz), per AxisViewer math
        double cx, cz;
        if (isNESW) {
            // x + z = K → closest point: x = (px - pz + K) / 2
            cx = (px - pz + blockK) / 2.0;
            cz = blockK - cx;
        } else {
            // x - z = K → closest point: x = (px + pz + K) / 2
            cx = (px + pz + blockK) / 2.0;
            cz = cx - blockK;
        }

        // Round cx to the nearest integer, then derive cz from the diagonal invariant so
        // that startX + startZ == blockK (NE-SW) or startX - startZ == blockK (NW-SE) exactly.
        // Independent Math.round() calls on cx and cz can violate this invariant (e.g.
        // when the player is 1 block off the axis, cx and cz are both *.5), which shifts
        // the entire block lane and breaks the anchor-update condition.
        int startX_i = (int) Math.round(cx);
        int startZ_i = isNESW ? blockK - startX_i : startX_i - blockK;

        return new DetectedHighway(bestId, bestLabel, bestCat,
            HighwayBuilder.HighwayType.Diagonal, dir,
            width, blockK, cx + 0.5, cz + 0.5, startX_i, startZ_i);
    }

    // -----------------------------------------------------------------------
    // Width lookup — driven by MusheorSystem → Highways settings
    // -----------------------------------------------------------------------

    private static int widthFor(HighwayCategory cat) {
        MusheorSystem m = MusheorSystem.Manager;
        if (m == null) return 4;
        return switch (cat) {
            case CARDINAL, RING -> m.cardinalHighwayWidth.get();
            case DIAGONAL, DIAMOND -> m.diagonalHighwayWidth.get();
            case GRID -> m.gridHighwayWidth.get();
        };
    }

    // -----------------------------------------------------------------------
    // Intersection suppression
    // -----------------------------------------------------------------------

    /**
     * Returns true if a rail block at railPos should be suppressed because it falls
     * inside another highway's pavement footprint.
     *
     * The player's own highway class is excluded automatically by skipping
     * parallel highway families based on the detected travel direction.
     */

    public static boolean isRailSuppressed(BlockPos railPos, DetectedHighway detected) {
        int rx = railPos.getX();
        int rz = railPos.getZ();

        MusheorSystem m = MusheorSystem.Manager;
        int cardinalW = (m != null) ? m.cardinalHighwayWidth.get() : 4;
        int diagonalW = (m != null) ? m.diagonalHighwayWidth.get() : 9;
        int gridW     = (m != null) ? m.gridHighwayWidth.get() : 3;
        // Use half-width + 1 margin for diagonals to cover both pavement and their own rail edge
        int diagHalf  = diagonalW / 2 + 1;

        boolean travelX    = (detected.direction == EAST  || detected.direction == WEST);
        boolean travelZ    = (detected.direction == NORTH || detected.direction == SOUTH);
        boolean travelNESW = (detected.direction == NORTH_EAST || detected.direction == SOUTH_WEST);
        boolean travelNWSE = (detected.direction == NORTH_WEST || detected.direction == SOUTH_EAST);

        // Half-widths used as the margin by which ring/grid endpoints extend past their
        // nominal axis value (the perpendicular road's pavement at the corner).
        int cardinalHalf = cardinalW / 2;
        int gridHalf     = gridW / 2;

        // --- N/S highways (constant X) — skip check when player travels N/S ---
        if (!travelZ) {
            // +Z/-Z cardinal at X=0 (unbounded)
            if (inFootprintX(rx, 0, cardinalW)) return true;

            // Ring N/S segments at X=±dist, bounded by |rz| ≤ dist+cardinalHalf.
            // Margin is the perpendicular road's half-width at the ring corner, NOT the
            // detection threshold — using CARDINAL_THRESHOLD here extended roads 8 blocks
            // past their actual end and suppressed diagonal rails incorrectly.
            for (double dist : getRingDistances()) {
                if (Math.abs(rz) <= dist + cardinalHalf) {
                    if (inFootprintX(rx,  (int) dist, cardinalW)) return true;
                    if (inFootprintX(rx, -(int) dist, cardinalW)) return true;
                }
            }

            // Grid N/S roads at X=n·GRID_STEP (pos) or -(n·GRID_STEP+1) (neg)
            if (Math.abs(rz) <= GRID_EXTENT + gridHalf) {
                for (int n = 1; n * GRID_STEP <= GRID_EXTENT; n++) {
                    if (inFootprintX(rx,  n * GRID_STEP,      gridW)) return true;
                    if (inFootprintX(rx, -(n * GRID_STEP + 1), gridW)) return true;
                }
            }
        }

        // --- E/W highways (constant Z) — skip check when player travels E/W ---
        if (!travelX) {
            // +X/-X cardinal at Z=0 (unbounded)
            if (inFootprintX(rz, 0, cardinalW)) return true;

            // Ring E/W segments at Z=±dist, bounded by |rx| ≤ dist+cardinalHalf
            for (double dist : getRingDistances()) {
                if (Math.abs(rx) <= dist + cardinalHalf) {
                    if (inFootprintX(rz,  (int) dist, cardinalW)) return true;
                    if (inFootprintX(rz, -(int) dist, cardinalW)) return true;
                }
            }

            // Grid E/W roads at Z=n·GRID_STEP (pos) or -(n·GRID_STEP+1) (neg)
            if (Math.abs(rx) <= GRID_EXTENT + gridHalf) {
                for (int n = 1; n * GRID_STEP <= GRID_EXTENT; n++) {
                    if (inFootprintX(rz,  n * GRID_STEP,      gridW)) return true;
                    if (inFootprintX(rz, -(n * GRID_STEP + 1), gridW)) return true;
                }
            }
        }

        // --- NE-SW diagonal highways (x+z=K) — skip when player travels NE-SW ---
        if (!travelNESW) {
            int nesw = rx + rz;
            // NE-SW pavement centers on block-sum K-1 (see detectDiagonal's blockK), so
            // suppression footprints are checked against K-1, not the raw render K.
            // Central NE-SW diagonal (K=0): unbounded, extends to infinity in both directions
            if (Math.abs(nesw + 1) <= diagHalf) return true;
            for (double dist : getDiamondDistances()) {
                // Each diamond leg exists only within its quadrant and TERMINATES at its
                // cardinal-axis vertex — the leg at x+z=+dist runs from (+dist,0) to (0,+dist)
                // (Q1: x≥0, z≥0). Bound at the vertex (0), not ±diagHalf: the crossing leg
                // ends at the vertex, so extending suppression past it would drop rails that
                // are actually required just beyond the endpoint. Past the vertex the cardinal
                // highway governs, and that is already covered by the unbounded cardinal checks.
                if (Math.abs(nesw - ((int) dist - 1)) <= diagHalf && rx >= 0 && rz >= 0) return true;  // Q1
                if (Math.abs(nesw + (int) dist + 1) <= diagHalf && rx <= 0 && rz <= 0) return true;  // Q3
            }
        }

        // --- NW-SE diagonal highways (x-z=K) — skip when player travels NW-SE ---
        if (!travelNWSE) {
            int nwse = rx - rz;
            // Central NW-SE diagonal (K=0): unbounded
            if (Math.abs(nwse) <= diagHalf) return true;
            for (double dist : getDiamondDistances()) {
                // Each leg terminates at its cardinal-axis vertex — bound at the vertex (0),
                // not ±diagHalf, so suppression does not bleed past the endpoint (see NE-SW).
                // x-z=+dist runs from (+dist,0) to (0,-dist): x≥0, z≤0 (Q4)
                // x-z=-dist runs from (-dist,0) to (0,+dist): x≤0, z≥0 (Q2)
                if (Math.abs(nwse - (int) dist) <= diagHalf && rx >= 0 && rz <= 0) return true;  // Q4
                if (Math.abs(nwse + (int) dist) <= diagHalf && rx <= 0 && rz >= 0) return true;  // Q2
            }
        }

        return false;
    }

    /**
     * Returns true if {@code pos} lies within the pavement footprint of {@code detected}
     * (i.e. within the highway's own lane, not a rail slot outside it).
     *
     * Used to decide whether a suppressed rail-level position should be actively cleared
     * (it overlaps our pavement → must be air) or simply ignored (it's our rail slot
     * occupying crossing-highway territory → leave the crossing rail alone).
     */
    public static boolean isWithinPavementFootprint(BlockPos pos, DetectedHighway detected) {
        if (detected.type == HighwayBuilder.HighwayType.Cardinal) {
            boolean travelX = (detected.direction == EAST || detected.direction == WEST);
            int perpCoord = travelX ? pos.getZ() : pos.getX();
            return inFootprintX(perpCoord, (int) detected.axisValue, detected.width);
        }
        // Diagonal: position is within our pavement when |u| ≤ HW
        boolean isNESW = (detected.direction == NORTH_EAST || detected.direction == SOUTH_WEST);
        int K = (int) detected.axisValue;
        int u = isNESW ? (pos.getX() + pos.getZ() - K) : (pos.getX() - pos.getZ() - K);
        int HW = (detected.width - 1) / 2;
        return Math.abs(u) <= HW;
    }

    /**
     * True if coord falls within the pavement footprint of a highway whose axis
     * integer block is at center with total width width.
     * Uses the same left/right bound logic as BlockPositions (even width: leftBound=W/2, rightBound=W/2-1).
     */
    private static boolean inFootprintX(int coord, int center, int width) {
        int halfLeft  = width / 2;
        int halfRight = (width % 2 == 0) ? halfLeft - 1 : halfLeft;
        return coord >= center - halfLeft && coord <= center + halfRight;
    }

    // -----------------------------------------------------------------------
    // Label formatting — mirrors netherhighways.org fmtDist() exactly
    // -----------------------------------------------------------------------

    public static String fmtDist(double d) {
        if (d >= 1_000_000) return stripZeros(String.format("%.3f", d / 1_000_000)) + "M";
        if (d >= 1_000)     return stripZeros(String.format("%.3f", d / 1_000)) + "k";
        return String.valueOf((long) d);
    }

    private static String stripZeros(String s) {
        return s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static String longStr(double d) {
        long l = (long) d;
        return (l == d) ? String.valueOf(l) : String.valueOf(d);
    }
}
