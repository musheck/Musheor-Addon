// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation.highway;

import musheor.compat.VersionHelper;
import musheor.utils.WorldUtils.Vec2d;
import musheor.utils.internal.PathingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;

/**
 * Tick-level execution layer for highway navigation.
 *
 * Drives the player through a pre-computed HighwayRouter.Route by:
 *   1. Aligning yaw toward the next waypoint
 *   2. Delegating bounce locomotion to KekBounce
 *   3. Detecting waypoint arrival and transitioning via Baritone
 *   4. Signalling completion or failure back to the owning module
 */
public class HighwayNavigator {

    // -------------------------------------------------------------------------
    // State machine
    // -------------------------------------------------------------------------

    public enum State {
        /** Rotating to face the next waypoint before launching. */
        ALIGNING,
        /** KekBounce is active, player is travelling along a highway. */
        BOUNCING,
        /** Close to the next waypoint — slowing down, preparing to transition. */
        APPROACHING_WAYPOINT,
        /** Baritone is walking the player to the exact intersection point. */
        TRANSITIONING,
        /** Baritone finished — turning head and waiting before resuming bounce. */
        SETTLING,
        /** Final waypoint reached. */
        DONE,
        /** Something went wrong. */
        FAILED
    }

    // -------------------------------------------------------------------------
    // Tuning constants
    // -------------------------------------------------------------------------

    public record Config(
        double approachRadius,
        double arriveRadius,
        int    alignTimeoutTicks,
        float  yawToleranceDeg,
        int    transitionGoalDist,
        int    settleTicks
    ) {
        public static Config defaults() {
            return new Config(80.0, 24.0, 40, 4.0f, 6, 15);
        }
    }

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final HighwayRouter.Route route;
    private final BounceController bounceController;
    private final Listener listener;
    private final Config config;

    private State  state          = State.ALIGNING;
    private int    legIndex       = 0;
    private int    alignTicks     = 0;
    private int    stuckTicks     = 0;
    private int    settleTicksLeft = 0;
    private Vec2d  lastPos        = null;

    // -------------------------------------------------------------------------
    // Listener interface — owning module gets callbacks
    // -------------------------------------------------------------------------

    public interface Listener {
        void onStateChange(State newState, String description);
        void onDone();
        void onFailed(String reason);
    }

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------


    public HighwayNavigator(HighwayRouter.Route route, Config config,
                            BounceController bounceController, Listener listener) {
        this.route            = route;
        this.config           = config;
        this.bounceController = bounceController;
        this.listener         = listener;
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    public State  getState()    { return state; }
    public int    getLegIndex() { return legIndex; }
    public HighwayRouter.Route getRoute() { return route; }

    /** Called every tick by the owning module. */
    public void tick() {
        if (mc.player == null || mc.world == null) return;
        if (state == State.DONE || state == State.FAILED) return;

        if (route.legs.isEmpty()) {
            finish();
            return;
        }

        switch (state) {
            case ALIGNING             -> tickAlign();
            case BOUNCING             -> tickBounce();
            case APPROACHING_WAYPOINT -> tickApproach();
            case TRANSITIONING        -> tickTransition();
            case SETTLING             -> tickSettle();
        }
    }

    /** Call this when the owning module is deactivated. */
    public void cancel() {
        stopBounce();
        if (PathingHelper.isPathing()) PathingHelper.cancel();
    }

    // -------------------------------------------------------------------------
    // State handlers
    // -------------------------------------------------------------------------

    private double legStartDistToWaypoint = Double.MAX_VALUE;

    private void tickAlign() {
        Vec2d target = currentWaypoint();
        float desiredYaw = yawToward(target);
        mc.player.setYaw(desiredYaw);

        float yawDiff = Math.abs(angleDiff(mc.player.getYaw(), desiredYaw));
        alignTicks++;

        if (yawDiff <= config.yawToleranceDeg() || alignTicks >= config.alignTimeoutTicks()) {
            alignTicks = 0;
            legStartDistToWaypoint = distToWaypoint(currentWaypoint()); // snapshot
            startBounce();
            transition(State.BOUNCING, "bouncing toward " + waypointLabel());
        }
    }

    private void tickBounce() {
        Vec2d target = currentWaypoint();
        double dist  = distToWaypoint(target);

        // Keep yaw pointed at the waypoint while bouncing
        if (!PathingHelper.isBusy()) {
            mc.player.setYaw(yawToward(target));
        }

        // Check for stuck
        checkStuck();

        // Only approach if we've actually made progress toward the waypoint
        if (dist < config.approachRadius() && dist < legStartDistToWaypoint) {
            transition(State.APPROACHING_WAYPOINT, "approaching " + waypointLabel());
        }
    }

    private void tickApproach() {
        Vec2d target = currentWaypoint();
        double dist  = distToWaypoint(target);

        mc.player.setYaw(yawToward(target));

        if (dist < config.arriveRadius()) {
            // Sanity check: make sure we're not counting a waypoint
            // that was behind us when we started this leg
            stopBounce();
            BlockPos goal = toBlockPos(target);
            PathingHelper.pathTo(goal);
            transition(State.TRANSITIONING, "transitioning at " + waypointLabel());
        }
    }

    private void tickTransition() {
        // isBusy() rather than isPathing(): the latter is false for the several ticks Baritone spends
        // calculating the path, which would end the transition before it ever started walking.
        if (!PathingHelper.isBusy()) {
            settleTicksLeft = config.settleTicks();
            transition(State.SETTLING, "settling at " + waypointLabel());
        }
    }

    private void tickSettle() {
        // Face toward the next leg's endpoint while we wait
        int nextWpIdx = legIndex + 2;
        Vec2d faceTarget = nextWpIdx < route.waypoints.size()
            ? route.waypoints.get(nextWpIdx)
            : currentWaypoint();
        mc.player.setYaw(yawToward(faceTarget));

        if (--settleTicksLeft <= 0) {
            advanceLeg();
        }
    }

    // -------------------------------------------------------------------------
    // Leg advancement
    // -------------------------------------------------------------------------

    private void advanceLeg() {
        legIndex++;

        if (legIndex >= route.legs.size()) {
            finish();
            return;
        }

        // Align to the new highway heading before resuming bounce
        startBounce();
        transition(State.ALIGNING, "aligning for leg " + legIndex + ": " + currentLeg().highway().name());
    }

    // -------------------------------------------------------------------------
    // KekBounce interaction
    // -------------------------------------------------------------------------

    public interface BounceController {
        void setBouncing(boolean active);
        boolean isBouncing();
    }

    private void startBounce() {
        bounceController.setBouncing(true);
    }

    private void stopBounce() {
        bounceController.setBouncing(false);
    }

    // -------------------------------------------------------------------------
    // Stuck detection
    // -------------------------------------------------------------------------

    private void checkStuck() {
        Vec2d pos = playerPos2d();

        if (lastPos != null) {
            double moved = HighwayNetwork.dist(pos, lastPos);
            if (moved < 0.5) {
                stuckTicks++;
            } else {
                stuckTicks = 0;
            }
        }

        lastPos = pos;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private HighwayRouter.Leg currentLeg() {
        return route.legs.get(legIndex);
    }

    private Vec2d currentWaypoint() {
        return route.waypoints.get(legIndex + 1);
    }

    // waypointLabel can now just show coordinates
    private String waypointLabel() {
        Vec2d wp = currentWaypoint();
        return String.format("(%.0f, %.0f)", wp.x(), wp.z());
    }

    private double distToWaypoint(Vec2d target) {
        Vec2d pos = playerPos2d();
        return HighwayNetwork.dist(pos, target);
    }

    private Vec2d playerPos2d() {
        return new Vec2d(mc.player.getX(), mc.player.getZ());
    }

    private BlockPos toBlockPos(Vec2d p) {
        return new BlockPos((int) p.x(), (int) VersionHelper.get().getPlayerPos().getY(), (int) p.z());
    }

    /**
     * Compute the Minecraft yaw (degrees) needed to face world point (tx, tz)
     * from the player's current position.
     *
     * Minecraft yaw: 0° = south (+Z), 90° = west (-X), -90° = east (+X), ±180° = north (-Z)
     */
    private float yawToward(Vec2d target) {
        double dx = target.x() - mc.player.getX();
        double dz = target.z() - mc.player.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /**
     * Signed angular difference, result in [-180, 180].
     */
    private float angleDiff(float a, float b) {
        float diff = (a - b) % 360f;
        if (diff > 180f)  diff -= 360f;
        if (diff < -180f) diff += 360f;
        return diff;
    }

    private void transition(State newState, String description) {
        state = newState;
        listener.onStateChange(newState, description);
    }

    private void finish() {
        stopBounce();
        state = State.DONE;
        listener.onDone();
    }

    private void fail(String reason) {
        stopBounce();
        if (PathingHelper.isPathing()) PathingHelper.cancel();
        state = State.FAILED;
        listener.onFailed(reason);
    }
}
