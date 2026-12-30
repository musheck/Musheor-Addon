// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation.highway;

import musheor.utils.WorldUtils.Vec2d;
import java.util.*;

public class HighwayRouter {

    // -------------------------------------------------------------------------
    // Public types
    // -------------------------------------------------------------------------

    public record Leg(
        Vec2d  from,
        Vec2d  to,
        HighwayNetwork.Highway highway,
        double distance
    ) {
        public String describe() {
            return String.format("[%s]  (%.0f, %.0f)  →  (%.0f, %.0f)  (%.0f blocks)",
                highway.name(), from.x(), from.z(), to.x(), to.z(), distance);
        }
    }

    public static class Route {
        public final List<Leg>   legs;
        public final double      totalDistance;
        public final List<Vec2d> waypoints;

        private Route(List<Leg> legs) {
            this.legs          = Collections.unmodifiableList(mergeCollinear(legs));
            this.totalDistance = this.legs.stream().mapToDouble(Leg::distance).sum();

            List<Vec2d> wp = new ArrayList<>();
            if (!this.legs.isEmpty()) wp.add(this.legs.get(0).from());
            for (Leg leg : this.legs) wp.add(leg.to());
            this.waypoints = Collections.unmodifiableList(wp);
        }

        public static Route empty() { return new Route(List.of()); }

        public String summary() {
            return String.format("%.0f blocks across %d leg%s",
                totalDistance, legs.size(), legs.size() == 1 ? "" : "s");
        }

        // Merge consecutive legs on the same highway going the same direction
        private static List<Leg> mergeCollinear(List<Leg> legs) {
            if (legs.size() < 2) return new ArrayList<>(legs);
            List<Leg> out = new ArrayList<>();
            Leg cur = legs.get(0);
            for (int i = 1; i < legs.size(); i++) {
                Leg next = legs.get(i);
                if (cur.highway().equals(next.highway()) && sameDirection(cur, next)) {
                    cur = new Leg(cur.from(), next.to(), cur.highway(),
                        cur.distance() + next.distance());
                } else {
                    out.add(cur);
                    cur = next;
                }
            }
            out.add(cur);
            return out;
        }

        private static boolean sameDirection(Leg a, Leg b) {
            double ax = a.to().x() - a.from().x(), az = a.to().z() - a.from().z();
            double bx = b.to().x() - b.from().x(), bz = b.to().z() - b.from().z();
            return (ax * bx + az * bz) > 0;
        }
    }

    // -------------------------------------------------------------------------
    // Entry point
    // -------------------------------------------------------------------------

    /**
     * Compute the simplest possible route from player position to goal.
     *
     * Strategy:
     *   1. Identify which highway the player is on (the closest one)
     *   2. Snap the goal to the nearest point on any highway
     *   3. If goal is on the same highway → single leg, done
     *   4. If goal is on a different highway → find best intersection, two legs
     *   5. If no direct intersection → Dijkstra fallback
     */
    public static Route compute(double px, double pz, double gx, double gz) {
        Vec2d player = new Vec2d(px, pz);

        // --- Step 1: What highway is the player on? ---
        HighwayNetwork.Highway playerHighway = closestHighway(px, pz);
        if (playerHighway == null) return null;

        // --- Step 2: Snap goal to nearest highway ---
        SnapResult goalSnap = snapToHighway(gx, gz);
        if (goalSnap == null) return null;

        Vec2d  goalPos     = goalSnap.point;
        HighwayNetwork.Highway goalHighway = goalSnap.highway;

        // --- Step 3: Same highway? Single leg ---
        if (playerHighway.equals(goalHighway)) {
            // Make sure goal is in a sensible direction
            // (snap may have found a point behind the player on the highway)
            return new Route(List.of(new Leg(player, goalPos, playerHighway,
                HighwayNetwork.dist(player, goalPos))));
        }

        // --- Step 4: Different highway — find best intersection ---
        Vec2d intersection = bestIntersection(playerHighway, goalHighway, player, goalPos);

        if (intersection != null) {
            Leg leg1 = new Leg(player, intersection, playerHighway,
                HighwayNetwork.dist(player, intersection));
            Leg leg2 = new Leg(intersection, goalPos, goalHighway,
                HighwayNetwork.dist(intersection, goalPos));
            return new Route(List.of(leg1, leg2));
        }

        // --- Step 5: No direct intersection — Dijkstra fallback ---
        return dijkstraFallback(player, playerHighway, goalPos, goalHighway);
    }

    // -------------------------------------------------------------------------
    // Core helpers
    // -------------------------------------------------------------------------

    /**
     * Returns the highway closest to the given position.
     * Returns null if nothing is within 150 blocks (player not on a highway).
     */
    private static HighwayNetwork.Highway closestHighway(double x, double z) {
        HighwayNetwork.Highway best     = null;
        double                 bestDist = Double.MAX_VALUE;
        Vec2d pos = new Vec2d(x, z);

        for (HighwayNetwork.Highway hw : HighwayNetwork.HIGHWAYS) {
            double d = HighwayNetwork.dist(hw.nearestPoint(x, z), pos);
            if (d < bestDist) { bestDist = d; best = hw; }
        }
        return (bestDist <= 150.0) ? best : null;
    }

    /**
     * Snaps a goal coordinate to the nearest point on the nearest highway.
     * Returns the snapped point and the highway it's on.
     */
    private static SnapResult snapToHighway(double x, double z) {
        HighwayNetwork.Highway best      = null;
        Vec2d                  bestPoint = null;
        double                 bestDist  = Double.MAX_VALUE;
        Vec2d pos = new Vec2d(x, z);

        for (HighwayNetwork.Highway hw : HighwayNetwork.HIGHWAYS) {
            Vec2d nearest = hw.nearestPoint(x, z);
            double d = HighwayNetwork.dist(nearest, pos);
            if (d < bestDist) { bestDist = d; bestPoint = nearest; best = hw; }
        }
        return (best != null) ? new SnapResult(bestPoint, best) : null;
    }

    private record SnapResult(Vec2d point, HighwayNetwork.Highway highway) {}

    /**
     * Find the best intersection of two highways, measured by total path cost:
     *   dist(player → intersection) + dist(intersection → goal)
     *
     * Tries all analytical intersections between the two highways,
     * returns the one with minimum total cost, or null if none exist
     * within the segments' extents.
     */
    private static Vec2d bestIntersection(
        HighwayNetwork.Highway hwA,
        HighwayNetwork.Highway hwB,
        Vec2d player,
        Vec2d goal) {

        // Collect all candidate intersections between hwA and hwB
        // We also check hwA against all highways that connect to hwB,
        // and vice versa, to handle cases where a direct intersection
        // doesn't exist but a nearby one does
        List<Vec2d> candidates = new ArrayList<>();

        Vec2d direct = HighwayNetwork.intersect(hwA, hwB);
        if (direct != null
            && hwA.contains(direct.x(), direct.z(), 1.0)
            && hwB.contains(direct.x(), direct.z(), 1.0)) {
            candidates.add(direct);
        }

        // Also check all known intersection nodes that lie on hwA —
        // one of them might also lie on hwB or close to it
        for (HighwayNetwork.Intersection node : HighwayNetwork.NODES) {
            if (hwA.contains(node.pos().x(), node.pos().z(), 1.0)
                && hwB.contains(node.pos().x(), node.pos().z(), 1.0)) {
                candidates.add(node.pos());
            }
        }

        if (candidates.isEmpty()) return null;

        // Pick the candidate that minimizes total travel distance
        Vec2d best     = null;
        double bestCost = Double.MAX_VALUE;

        for (Vec2d candidate : candidates) {
            // Penalize intersections that are in the wrong direction
            // (i.e. the intersection takes us further from the goal first)
            double cost = HighwayNetwork.dist(player, candidate)
                + HighwayNetwork.dist(candidate, goal);

            // Small penalty if intersection is "behind" us relative to goal
            double directDist = HighwayNetwork.dist(player, goal);
            if (cost > directDist * 1.5) continue; // skip obviously bad detours

            if (cost < bestCost) { bestCost = cost; best = candidate; }
        }

        return best;
    }

    // -------------------------------------------------------------------------
    // Dijkstra fallback (only used when no direct intersection exists)
    // -------------------------------------------------------------------------

    private static Route dijkstraFallback(
        Vec2d player,
        HighwayNetwork.Highway playerHighway,
        Vec2d goal,
        HighwayNetwork.Highway goalHighway) {

        // Find nearest node on player's highway (ahead toward goal)
        int startNode = nearestNodeAhead(playerHighway, player, goal);
        int goalNode  = nearestNodeOnHighway(goalHighway, goal);

        if (startNode < 0 || goalNode < 0) return null;
        if (startNode == goalNode) return Route.empty();

        Map<Integer, List<HighwayNetwork.Edge>> adj = HighwayNetwork.adjacencyList();
        int n = HighwayNetwork.NODES.size();
        double[]              dist     = new double[n];
        int[]                 prev     = new int[n];
        HighwayNetwork.Edge[] prevEdge = new HighwayNetwork.Edge[n];
        boolean[]             visited  = new boolean[n];

        Arrays.fill(dist, Double.MAX_VALUE);
        Arrays.fill(prev, -1);
        dist[startNode] = 0;

        PriorityQueue<long[]> pq = new PriorityQueue<>(
            Comparator.comparingDouble(a -> Double.longBitsToDouble(a[0])));
        pq.offer(new long[]{Double.doubleToLongBits(0.0), startNode});

        while (!pq.isEmpty()) {
            long[] top  = pq.poll();
            int    curr = (int) top[1];
            double d    = Double.longBitsToDouble(top[0]);
            if (visited[curr]) continue;
            visited[curr] = true;
            if (curr == goalNode) break;
            for (HighwayNetwork.Edge edge : adj.getOrDefault(curr, List.of())) {
                double nd = d + edge.distance();
                if (nd < dist[edge.to()]) {
                    dist[edge.to()]     = nd;
                    prev[edge.to()]     = curr;
                    prevEdge[edge.to()] = edge;
                    pq.offer(new long[]{Double.doubleToLongBits(nd), edge.to()});
                }
            }
        }

        if (dist[goalNode] == Double.MAX_VALUE) return null;

        // Reconstruct
        List<Leg> legs = new ArrayList<>();
        int cur = goalNode;
        while (prev[cur] != -1) {
            int from = prev[cur];
            HighwayNetwork.Edge edge = prevEdge[cur];
            legs.add(new Leg(
                HighwayNetwork.NODES.get(from).pos(),
                HighwayNetwork.NODES.get(cur).pos(),
                edge.highway(),
                edge.distance()
            ));
            cur = from;
        }
        Collections.reverse(legs);

        // Prepend player→startNode approach if needed
        Vec2d startPos = HighwayNetwork.NODES.get(startNode).pos();
        if (HighwayNetwork.dist(player, startPos) > 10.0) {
            legs.add(0, new Leg(player, startPos, playerHighway,
                HighwayNetwork.dist(player, startPos)));
        }

        // Append last leg to actual goal if needed
        Vec2d lastPos = legs.isEmpty() ? player : legs.get(legs.size() - 1).to();
        if (HighwayNetwork.dist(lastPos, goal) > 10.0) {
            legs.add(new Leg(lastPos, goal, goalHighway,
                HighwayNetwork.dist(lastPos, goal)));
        }

        return new Route(legs);
    }

    /**
     * Find the best entry node on {@code hw} for a player at {@code from} heading toward
     * {@code goal}. Uses a combined cost heuristic: dist(player→node) + dist(node→goal),
     * so a nearby intersection slightly behind the player is preferred over a distant
     * one ahead when the backward detour is short.
     */
    private static int nearestNodeAhead(
        HighwayNetwork.Highway hw, Vec2d from, Vec2d goal) {
        List<Integer> candidates = HighwayNetwork.nodesOnHighway(hw);
        int best = -1; double bestCost = Double.MAX_VALUE;
        for (int idx : candidates) {
            Vec2d p = HighwayNetwork.NODES.get(idx).pos();
            double cost = HighwayNetwork.dist(from, p) + HighwayNetwork.dist(p, goal);
            if (cost < bestCost) { bestCost = cost; best = idx; }
        }
        return best;
    }

    private static int nearestNodeOnHighway(
        HighwayNetwork.Highway hw, Vec2d target) {
        List<Integer> candidates = HighwayNetwork.nodesOnHighway(hw);
        int best = -1; double bestDist = Double.MAX_VALUE;
        for (int idx : candidates) {
            double d = HighwayNetwork.dist(target,
                HighwayNetwork.NODES.get(idx).pos());
            if (d < bestDist) { bestDist = d; best = idx; }
        }
        return best;
    }

}
