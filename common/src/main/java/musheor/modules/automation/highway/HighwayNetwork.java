// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation.highway;

import musheor.utils.WorldUtils.Vec2d;
import musheor.utils.system.HighwayNetworkManager;
import java.util.*;

/**
 * Precomputed graph of all known 2b2t highways and their intersections.
 *
 * Coordinate convention: X = east/west, Z = north/south (matching Minecraft).
 * All highways are defined analytically from the AxisViewer constants.
 *
 * Nodes  = intersections (where two or more highways cross)
 * Edges  = highway segments between adjacent nodes on the same highway,
 *          weighted by Euclidean distance.
 *
 * Ring and diamond distances are fetched remotely via HighwayNetworkManager
 * so they can be updated from the GitHub repo without recompiling the addon.
 */
public class HighwayNetwork {

    // -------------------------------------------------------------------------
    // Server key — used to look up this server's config in the remote data
    // -------------------------------------------------------------------------

    public static final String SERVER_KEY = "2b2t";

    // -------------------------------------------------------------------------
    // Highway definitions
    // -------------------------------------------------------------------------

    public enum HighwayType {
        CARDINAL,   // The +X, -X, +Z, -Z axes (X=0 or Z=0)
        DIAGONAL,   // 45-degree axes (X=Z, X=-Z)
        RING_ROAD,  // Square rings at fixed distances
        DIAMOND,    // Diamond-shaped 45-degree segments
        GRID        // Grid highways every 5000 blocks (±50000 limit)
    }

    /**
     * A single highway line.
     *
     * For CARDINAL / DIAGONAL / RING_ROAD / GRID:
     *   isHorizontal=true  → line runs along X at constant Z = constCoord
     *   isHorizontal=false → line runs along Z at constant X = constCoord
     *
     * For DIAGONAL:
     *   equation is X - Z = constCoord  (pos diagonal, slope +1)
     *   or         X + Z = constCoord  (neg diagonal, slope -1)
     *   isSum=true means X+Z=constCoord, isSum=false means X-Z=constCoord.
     *
     * minCoord / maxCoord clamp the segment (Double.NEGATIVE/POSITIVE_INFINITY for
     * infinite lines). The clamping axis is the *running* axis (X for horizontal, Z for
     * vertical, X for diagonals).
     */
    public record Highway(
        String      name,
        HighwayType type,
        boolean     isHorizontal, // true = runs along X; false = runs along Z; for diag = isSum
        double      constCoord,   // the fixed coordinate (Z for horiz, X for vert, K for diag)
        double      minCoord,     // min on running axis (X or Z)
        double      maxCoord      // max on running axis
    ) {
        static final double INF = Double.MAX_VALUE;

        /** Cardinal: Z=0 (runs along X) */
        static Highway cardinalZ() {
            return new Highway("+X/-X axis (Z=0)", HighwayType.CARDINAL, true, 0, -INF, INF);
        }

        /** Cardinal: X=0 (runs along Z) */
        static Highway cardinalX() {
            return new Highway("+Z/-Z axis (X=0)", HighwayType.CARDINAL, false, 0, -INF, INF);
        }

        /** Diagonal: X - Z = 0 → X=Z */
        static Highway diagPos() {
            return new Highway("diagonal (X=Z)", HighwayType.DIAGONAL, false, 0, -INF, INF);
        }

        /** Diagonal: X + Z = 0 → X=-Z */
        static Highway diagNeg() {
            return new Highway("diagonal (X=-Z)", HighwayType.DIAGONAL, true, 0, -INF, INF);
        }

        /** Ring road horizontal side at Z=coord, running from X=-|coord| to X=+|coord| */
        static Highway ringH(double coord) {
            double limit = Math.abs(coord);
            return new Highway(
                String.format("ring road Z=%.0f", coord),
                HighwayType.RING_ROAD, true, coord, -limit, limit);
        }

        /** Ring road vertical side at X=coord, running from Z=-|coord| to Z=+|coord| */
        static Highway ringV(double coord) {
            double limit = Math.abs(coord);
            return new Highway(
                String.format("ring road X=%.0f", coord),
                HighwayType.RING_ROAD, false, coord, -limit, limit);
        }

        /**
         * Diamond segment.
         *
         * isSum=true  → X+Z=K, x runs [0, K] for K>0 or [K, 0] for K<0
         * isSum=false → X-Z=K, x runs [0, K] for K>0 or [K, 0] for K<0
         */
        static Highway diamond(boolean isSum, double K) {
            double minX = Math.min(0, K);
            double maxX = Math.max(0, K);
            String eq = isSum
                ? String.format("diamond X+Z=%.0f", K)
                : String.format("diamond X-Z=%.0f", K);
            // We reuse isHorizontal as "isSum" for diagonal highways.
            return new Highway(eq, HighwayType.DIAMOND, isSum, K, minX, maxX);
        }

        /** Grid line: horizontal (Z=coord) running ±50000.5 */
        static Highway gridH(double coord) {
            return new Highway(
                String.format("grid Z=%.1f", coord),
                HighwayType.GRID, true, coord, -50000.5, 50000.5);
        }

        /** Grid line: vertical (X=coord) running ±50000.5 */
        static Highway gridV(double coord) {
            return new Highway(
                String.format("grid X=%.1f", coord),
                HighwayType.GRID, false, coord, -50000.5, 50000.5);
        }

        /** Returns true if this is a diagonal-type highway (DIAGONAL or DIAMOND) */
        boolean isDiagonal() {
            return type == HighwayType.DIAGONAL || type == HighwayType.DIAMOND;
        }

        /**
         * True if point (x, z) lies on this highway segment (within tolerance).
         */
        boolean contains(double x, double z, double tol) {
            return switch (type) {
                case CARDINAL, RING_ROAD, GRID -> {
                    if (isHorizontal) {
                        // horizontal: z = constCoord, x in [min,max]
                        yield Math.abs(z - constCoord) <= tol
                            && x >= minCoord - tol && x <= maxCoord + tol;
                    } else {
                        // vertical: x = constCoord, z in [min,max]
                        yield Math.abs(x - constCoord) <= tol
                            && z >= minCoord - tol && z <= maxCoord + tol;
                    }
                }
                case DIAGONAL -> {
                    // X+Z=0 or X-Z=0 (both pass through origin, infinite)
                    double val = isHorizontal ? (x + z) : (x - z);
                    yield Math.abs(val - constCoord) <= tol;
                }
                case DIAMOND -> {
                    // isHorizontal reused as isSum for diamonds
                    double val = isHorizontal ? (x + z) : (x - z);
                    yield Math.abs(val - constCoord) <= tol
                        && x >= minCoord - tol && x <= maxCoord + tol;
                }
            };
        }

        /**
         * Clamp a running-axis coordinate to this segment's extent.
         * For diagonal/diamond, the running axis is X.
         */
        double clampRunning(double coord) {
            return Math.max(minCoord, Math.min(maxCoord, coord));
        }

        /**
         * Project world point (x, z) onto this highway and return
         * the nearest point on the segment.
         */
        Vec2d nearestPoint(double x, double z) {
            return switch (type) {
                case CARDINAL, RING_ROAD, GRID -> {
                    if (isHorizontal) {
                        double cx = clampRunning(x);
                        yield new Vec2d(cx, constCoord);
                    } else {
                        double cz = clampRunning(z);
                        yield new Vec2d(constCoord, cz);
                    }
                }
                case DIAGONAL -> {
                    // Line through origin. isHorizontal=true means X+Z=0 → dir (-1,1)/√2
                    // Closest point on infinite line:
                    if (isHorizontal) { // X+Z=0
                        double px = (x - z) / 2.0;
                        double pz = -px;
                        yield new Vec2d(px, pz);
                    } else { // X-Z=0
                        double px = (x + z) / 2.0;
                        double pz = px;
                        yield new Vec2d(px, pz);
                    }
                }
                case DIAMOND -> {
                    boolean isSum = isHorizontal;
                    // Closest point on infinite line, then clamp X to [minCoord, maxCoord]
                    double cx = isSum ? (x - z + constCoord) / 2.0 : (x + z + constCoord) / 2.0;
                    cx = clampRunning(cx);
                    double cz = isSum ? constCoord - cx : cx - constCoord;
                    yield new Vec2d(cx, cz);
                }
            };
        }
    }

    // -------------------------------------------------------------------------
    // Graph nodes and edges
    // -------------------------------------------------------------------------

    /** An intersection: a world point where two or more highways meet. */
    public record Intersection(
        Vec2d          pos,
        List<Highway>  highways  // which highways pass through here
    ) {
        /** Human-readable label, e.g. "ring road Z=500 × +Z/-Z axis (X=0)" */
        public String label() {
            if (highways.size() == 1) return highways.get(0).name();
            return highways.get(0).name() + " × " + highways.get(1).name();
        }
    }

    /** A weighted edge in the graph: two intersection indices + distance. */
    public record Edge(int from, int to, double distance, Highway highway) {}

    // -------------------------------------------------------------------------
    // Remote distance arrays — delegated to HighwayNetworkManager
    // Falls back to hardcoded values automatically if the fetch hasn't
    // completed yet or if the remote endpoint is unreachable.
    // -------------------------------------------------------------------------

    public static double[] getRingDistances() {
        return HighwayNetworkManager.getInstance().getRingDistances(SERVER_KEY);
    }

    public static double[] getDiamondDistances() {
        return HighwayNetworkManager.getInstance().getDiamondDistances(SERVER_KEY);
    }

    // -------------------------------------------------------------------------
    // Precomputed graph
    // -------------------------------------------------------------------------

    public static final List<Highway>      HIGHWAYS;
    public static final List<Intersection> NODES;
    public static final List<Edge>         EDGES;

    static {
        HIGHWAYS = buildHighways();
        NODES    = buildIntersections(HIGHWAYS);
        EDGES    = buildEdges(HIGHWAYS, NODES);
    }

    // -------------------------------------------------------------------------
    // Graph construction
    // -------------------------------------------------------------------------

    private static List<Highway> buildHighways() {
        List<Highway> h = new ArrayList<>();

        // Cardinals
        h.add(Highway.cardinalZ());
        h.add(Highway.cardinalX());

        // Diagonals
        h.add(Highway.diagPos());
        h.add(Highway.diagNeg());

        // Ring roads (4 sides each)
        for (double d : getRingDistances()) {
            h.add(Highway.ringH( d));
            h.add(Highway.ringH(-d));
            h.add(Highway.ringV( d));
            h.add(Highway.ringV(-d));
        }

        // Diamond highways (4 quadrant segments each)
        for (double d : getDiamondDistances()) {
            h.add(Highway.diamond(true,   d));  // X+Z= d,  x in [0,  d]
            h.add(Highway.diamond(true,  -d));  // X+Z=-d,  x in [-d, 0]
            h.add(Highway.diamond(false,  d));  // X-Z= d,  x in [0,  d]
            h.add(Highway.diamond(false, -d));  // X-Z=-d,  x in [-d, 0]
        }

        // Grid highways (every 5000, both axes, ±50000)
        for (int i = 1; i <= 10; i++) {
            double coord = i * 5000.0 + 0.5;
            h.add(Highway.gridH( coord));
            h.add(Highway.gridH(-coord));
            h.add(Highway.gridV( coord));
            h.add(Highway.gridV(-coord));
        }

        return Collections.unmodifiableList(h);
    }

    /**
     * Analytically compute all pairwise intersections between highways.
     * Points that are duplicates (within 1-block tolerance) are merged.
     */
    private static List<Intersection> buildIntersections(List<Highway> highways) {
        // Map from rounded position key → list of highways passing through it
        Map<String, List<Highway>> byPos = new LinkedHashMap<>();

        for (int i = 0; i < highways.size(); i++) {
            for (int j = i + 1; j < highways.size(); j++) {
                Highway a = highways.get(i);
                Highway b = highways.get(j);

                Vec2d pt = intersect(a, b);
                if (pt == null) continue;

                // Check both highways actually contain this point
                if (!a.contains(pt.x(), pt.z(), 1.0)) continue;
                if (!b.contains(pt.x(), pt.z(), 1.0)) continue;

                String key = roundKey(pt);
                byPos.computeIfAbsent(key, k -> new ArrayList<>()).add(a);
                byPos.get(key).add(b);
            }
        }

        // Deduplicate highway references per position
        List<Intersection> nodes = new ArrayList<>();
        for (var entry : byPos.entrySet()) {
            Vec2d pos = parseKey(entry.getKey());
            List<Highway> unique = entry.getValue().stream().distinct().toList();
            nodes.add(new Intersection(pos, unique));
        }

        return Collections.unmodifiableList(nodes);
    }

    /**
     * Build edges: two nodes are connected if they share a highway and there
     * is no other node on that same highway between them.
     */
    private static List<Edge> buildEdges(List<Highway> highways, List<Intersection> nodes) {
        List<Edge> edges = new ArrayList<>();

        for (Highway hw : highways) {
            // Collect all nodes on this highway, sorted along the running axis
            List<Integer> onHw = new ArrayList<>();
            for (int i = 0; i < nodes.size(); i++) {
                Vec2d p = nodes.get(i).pos();
                if (hw.contains(p.x(), p.z(), 1.0)) onHw.add(i);
            }

            // Sort by running coordinate
            onHw.sort((a, b) -> {
                Vec2d pa = nodes.get(a).pos();
                Vec2d pb = nodes.get(b).pos();
                double ca = runningCoord(hw, pa);
                double cb = runningCoord(hw, pb);
                return Double.compare(ca, cb);
            });

            // Link adjacent nodes
            for (int k = 0; k < onHw.size() - 1; k++) {
                int from = onHw.get(k);
                int to   = onHw.get(k + 1);
                Vec2d pf = nodes.get(from).pos();
                Vec2d pt = nodes.get(to).pos();
                double dist = dist(pf, pt);
                edges.add(new Edge(from, to, dist, hw));
                edges.add(new Edge(to, from, dist, hw));
            }
        }

        return Collections.unmodifiableList(edges);
    }

    // -------------------------------------------------------------------------
    // Intersection math
    // -------------------------------------------------------------------------

    /**
     * Analytically compute where two highways cross.
     * Returns null if parallel / coincident / no solution.
     */
    static Vec2d intersect(Highway a, Highway b) {
        // Classify each highway into a canonical line form:
        // ax*x + az*z = c
        // Then solve the 2x2 system.

        double[] la = toLinear(a);
        double[] lb = toLinear(b);
        if (la == null || lb == null) return null;

        // la = {ax, az, ca}, lb = {bx, bz, cb}
        double det = la[0] * lb[1] - lb[0] * la[1];
        if (Math.abs(det) < 1e-9) return null; // parallel

        double x = (la[2] * lb[1] - lb[2] * la[1]) / det;
        double z = (la[0] * lb[2] - lb[0] * la[2]) / det;

        return new Vec2d(x, z);
    }

    /**
     * Convert a highway to linear form [ax, az, c] where ax*x + az*z = c.
     */
    private static double[] toLinear(Highway hw) {
        return switch (hw.type()) {
            case CARDINAL, RING_ROAD, GRID -> hw.isHorizontal()
                ? new double[]{0, 1, hw.constCoord()} // z = constCoord
                : new double[]{1, 0, hw.constCoord()}; // x = constCoord
            case DIAGONAL -> hw.isHorizontal()
                ? new double[]{1, 1, hw.constCoord()} // x+z = constCoord (=0)
                : new double[]{1, -1, hw.constCoord()}; // x-z = constCoord (=0)
            case DIAMOND -> hw.isHorizontal()
                ? new double[]{1, 1, hw.constCoord()} // x+z = K
                : new double[]{1, -1, hw.constCoord()}; // x-z = K
        };
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** Get the running-axis coordinate of a point on a highway. */
    private static double runningCoord(Highway hw, Vec2d p) {
        return (hw.isDiagonal()) ? p.x() : (hw.isHorizontal() ? p.x() : p.z());
    }

    public static double dist(Vec2d a, Vec2d b) {
        double dx = a.x() - b.x(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Round a point to the nearest block for deduplication keying. */
    private static String roundKey(Vec2d p) {
        return Math.round(p.x()) + "," + Math.round(p.z());
    }

    private static Vec2d parseKey(String key) {
        String[] parts = key.split(",");
        return new Vec2d(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]));
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Find all highways that pass within {@code tolerance} blocks of world point (x, z).
     * Used to determine which highway(s) the player is currently standing on.
     */
    public static List<Highway> highwaysNear(double x, double z, double tolerance) {
        List<Highway> result = new ArrayList<>();
        for (Highway hw : HIGHWAYS) {
            Vec2d nearest = hw.nearestPoint(x, z);
            if (dist(nearest, new Vec2d(x, z)) <= tolerance) {
                result.add(hw);
            }
        }
        return result;
    }

    /** All node indices whose position lies on the given highway. */
    public static List<Integer> nodesOnHighway(Highway hw) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < NODES.size(); i++) {
            Vec2d p = NODES.get(i).pos();
            if (hw.contains(p.x(), p.z(), 1.0)) result.add(i);
        }
        return result;
    }

    /**
     * Find the nearest intersection node to a world point (x, z).
     * Used to snap player/goal positions into the graph.
     */
    public static int nearestNode(double x, double z) {
        int    best     = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < NODES.size(); i++) {
            double d = dist(NODES.get(i).pos(), new Vec2d(x, z));
            if (d < bestDist) { bestDist = d; best = i; }
        }
        return best;
    }

    /**
     * Find the nearest node to a goal position by first snapping to the
     * nearest highway, then finding the closest node on that highway.
     * More accurate than raw nearestNode() for goal snapping.
     */
    public static int nearestNodeToGoal(double x, double z) {
        Vec2d pos = new Vec2d(x, z);

        // Find the closest highway to the goal
        Highway bestHighway = null;
        double bestHighwayDist = Double.MAX_VALUE;
        for (Highway hw : HIGHWAYS) {
            Vec2d nearest = hw.nearestPoint(x, z);
            double d = dist(nearest, pos);
            if (d < bestHighwayDist) {
                bestHighwayDist = d;
                bestHighway = hw;
            }
        }

        if (bestHighway == null) return nearestNode(x, z);

        // Find the nearest node on that highway
        return nearestNodeOnHighway(x, z, bestHighway);
    }

    /**
     * Find the nearest node that lies on a specific highway.
     * Used to find the entry point when the player is mid-segment.
     */
    public static int nearestNodeOnHighway(double x, double z, Highway hw) {
        int    best     = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < NODES.size(); i++) {
            Intersection node = NODES.get(i);
            if (!node.highways().contains(hw)) continue;
            double d = dist(node.pos(), new Vec2d(x, z));
            if (d < bestDist) { bestDist = d; best = i; }
        }
        return best;
    }

    /**
     * Adjacency list view of the graph, for use by the router.
     * Returns a map from node index → list of outgoing edges.
     */
    public static Map<Integer, List<Edge>> adjacencyList() {
        Map<Integer, List<Edge>> adj = new HashMap<>();
        for (int i = 0; i < NODES.size(); i++) adj.put(i, new ArrayList<>());
        for (Edge e : EDGES) adj.get(e.from()).add(e);
        return adj;
    }
}
