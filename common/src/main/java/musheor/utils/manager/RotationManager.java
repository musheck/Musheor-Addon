// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.manager;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec2f;

import static musheor.utils.Handlers.mc;

/**
 * Server-side rotation override, split so the camera is NEVER moved.
 *
 * A module publishes the desired yaw/pitch each tick (in TickEvent.Pre). Consumers read it WITHOUT ever
 * touching the real player rotation the camera renders from:
 *   - MixinEntity             -> overrides getRotationVector() so gliding physics glide in this direction
 *   - MixinLivingEntity       -> runs travel()/jump() with this rotation, so GROUND physics match it too
 *   - MixinClientPlayerEntity -> spoofs only the outgoing movement packet with this rotation
 *   - MixinKeyboardInput      -> rewrites the movement input so it still means what the player pressed
 *   - MixinPlayerEntityRenderer -> snaps the player MODEL (bodyYaw/pitch) to this rotation
 *
 * The value must survive from Pre through every render frame until the next tick, so it is NOT cleared
 * mid-tick. The publishing module drops it ({@link #release(int)} at the start of its tick when it wants no
 * override, {@link #clear()} on disable).
 *
 * ── Why the input has to be rewritten ─────────────────────────────────────────────────────────────────
 * Grim does not check the rotation and the movement separately: it simulates the tick from the rotation and
 * the inputs we send and compares the result to the position we send. Publishing a rotation therefore
 * REDEFINES what "forward" means server-side. Walk north with W held while the packet claims we face east
 * and the server predicts us moving east — it sets us back, every tick, for as long as the override is up.
 *
 * So whenever a yaw is published and the player is moving, {@link #rewriteInput} re-encodes the keys into
 * the 8-way input that, read in the PUBLISHED yaw frame, produces the direction the player actually asked
 * for. Vanilla can only ever express 8 directions relative to where you face, so the result is snapped to
 * the nearest 45° — the same granularity the player already has — and the client physics use the published
 * yaw as well ({@link MixinLivingEntity} wraps travel()). Client, model and server then all describe one
 * motion, which is exactly what Grim wants to see.
 */
public class RotationManager {

    // ── priorities ────────────────────────────────────────────────────────────
    // Two publishers can want the rotation in the same tick (printing while flying, say), and module tick
    // order is arbitrary, so "last writer wins" made them alternate every tick. Higher priority wins for
    // the tick; equal priority still means last writer wins.

    /** Steering: flight, bounce, omni-direction. The rotation IS the direction we want to travel. */
    public static final int MOVEMENT = 0;
    /** Interaction: a placement that only lands correctly when we face a particular way. Beats steering. */
    public static final int INTERACT = 10;

    /**
     * What the published yaw means for the player's movement input.
     *
     * {@code Preserve} — the yaw was published for some other reason (a placement), so keep walking where
     * the keys point: the input is re-encoded against the published yaw. {@code Forward} — the yaw IS the
     * direction we want to move, so collapse the keys onto forward.
     */
    public enum MoveMode { Preserve, Forward }

    private static Float yaw   = null;
    private static Float pitch = null;

    private static int priority;
    private static int stampAge = Integer.MIN_VALUE;
    private static MoveMode moveMode = MoveMode.Preserve;
    private static boolean inputManaged;

    // ── publishing ────────────────────────────────────────────────────────────

    /** Publishes a steering yaw (see {@link #MOVEMENT}). */
    public static void setServerYaw(float y)   { setYaw(y, MOVEMENT); }
    /** Publishes a steering pitch (see {@link #MOVEMENT}). */
    public static void setServerPitch(float p) { setPitch(p, MOVEMENT); }

    /** @return false when a higher-priority publisher already owns this tick and nothing was written. */
    public static boolean setYaw(float y, int prio) {
        if (!claim(prio)) return false;
        yaw = y;
        return true;
    }

    /** @return false when a higher-priority publisher already owns this tick and nothing was written. */
    public static boolean setPitch(float p, int prio) {
        if (!claim(prio)) return false;
        pitch = p;
        return true;
    }

    public static void setMoveMode(MoveMode mode, int prio) {
        if (!claim(prio)) return;
        moveMode = mode;
    }

    /** Drops the override unconditionally — for onDeactivate, where the module is gone either way. */
    public static void clear() {
        yaw = null;
        pitch = null;
        priority = MOVEMENT;
        moveMode = MoveMode.Preserve;
        stampAge = Integer.MIN_VALUE;
    }

    /**
     * Drops the override only if it is ours to drop: nobody has published yet this tick, or the standing
     * publish is at our own priority. A module calls this at the top of its tick when it does not want an
     * override this time, and a module that ran earlier in the same tick keeps the one it just published.
     */
    public static void release(int prio) {
        if (stale() || priority == prio) clear();
    }

    /**
     * True once nobody has published since the last game tick, which makes the standing priority claim
     * expired: the first publisher of a new tick always gets it, whatever ran last tick.
     *
     * Keyed on the player's age rather than a hook of our own because every publisher runs in TickEvent.Pre,
     * which is posted before the player ticks — so age is stable across the whole publishing window and
     * has always moved by the time the next window opens.
     */
    private static boolean stale() {
        return mc.player == null || mc.player.age != stampAge;
    }

    private static boolean claim(int prio) {
        boolean fresh = stale();
        if (!fresh && prio < priority) return false;

        // A new owner brings its own movement mode, so reset to the safe default rather than inheriting the
        // last one. Without this, a placement taking the tick off a fly module would keep that module's
        // Forward mode and collapse the keys onto the rotation it just published — dragging the player onto
        // the block's facing, which is the exact opposite of what taking the rotation over should cost.
        // Every publisher that wants Forward re-asserts it each tick, so nothing legitimate is lost.
        if (fresh || prio > priority) moveMode = MoveMode.Preserve;

        priority = prio;
        stampAge = mc.player != null ? mc.player.age : Integer.MIN_VALUE;
        return true;
    }

    // ── reading ───────────────────────────────────────────────────────────────

    public static boolean isActive() { return yaw != null || pitch != null; }

    /** Priority the standing publish was made at. Only meaningful while {@link #isActive()}. */
    public static int ownerPriority() { return priority; }

    /**
     * True when the rotation currently on the wire belongs to something other than a steering module — a
     * placement that needs us facing a particular way.
     *
     * Movement code reads this to keep its hands off the throttle. Anything that applies THRUST along
     * "our" look — firing a firework, forcing velocity along the flight vector — would be applying it
     * along the borrowed rotation instead, which is how a two-tick placement turns into being launched
     * sideways or straight up (a block wanting a ±90 pitch aims the boost at the sky).
     *
     * The glide itself still follows the borrowed rotation and that is not ours to opt out of: the server
     * derives elytra velocity from the rotation it was given, so any attempt to glide elsewhere is a
     * desync Grim sets us back for. But without an impulse behind it, that is a bend and not a brick.
     */
    public static boolean outranksMovement() { return isActive() && priority > MOVEMENT; }

    public static Float getPendingYaw()   { return yaw; }
    public static Float getPendingPitch() { return pitch; }

    /** Effective rotation, falling back to the real value for any axis that isn't overridden. */
    public static float yawOr(float fallback)   { return yaw   != null ? yaw   : fallback; }
    public static float pitchOr(float fallback) { return pitch != null ? pitch : fallback; }

    /**
     * True when {@link #rewriteInput} rewrote this tick's movement input, i.e. the client's ground physics
     * must turn with the published yaw for the rewrite to mean what it says.
     */
    public static boolean isInputManaged() { return inputManaged; }

    // ── movement input ────────────────────────────────────────────────────────

    /**
     * The eight inputs vanilla can express, indexed by 45° steps LEFT of forward (the direction a positive
     * yaw offset turns towards), as (sideways, forward). Sideways is +1 for A and -1 for D, matching
     * KeyboardInput, and a diagonal is left at the raw (±1, ±1) vanilla itself produces.
     */
    private static final Vec2f[] INPUTS = {
        new Vec2f( 0f,  1f),  // 0°   forward
        new Vec2f(-1f,  1f),  // 45°  forward + right
        new Vec2f(-1f,  0f),  // 90°  right
        new Vec2f(-1f, -1f),  // 135° back + right
        new Vec2f( 0f, -1f),  // 180° back
        new Vec2f( 1f, -1f),  // 225° back + left
        new Vec2f( 1f,  0f),  // 270° left
        new Vec2f( 1f,  1f),  // 315° forward + left
    };

    /**
     * Re-encodes one tick of movement input so it still describes the player's intended direction once the
     * server reads it against the published yaw. Called from MixinKeyboardInput at the TAIL of tick(), with
     * the input vanilla just computed.
     *
     * @param current vanilla's freshly computed input, as (sideways, forward)
     * @return the input to use instead, or null to leave vanilla's input alone
     */
    public static Vec2f rewriteInput(Vec2f current) {
        inputManaged = false;

        // No published yaw means "forward" already means the same thing on both ends — nothing to fix.
        if (yaw == null || mc.player == null) return null;
        if (Math.abs(current.x) <= 1e-4f && Math.abs(current.y) <= 1e-4f) return null;

        int step;
        if (moveMode == MoveMode.Forward) {
            // The publisher aimed the yaw at the direction it wants to travel, so forward is the answer by
            // construction. Taking it directly (rather than deriving it) keeps a publisher that offsets the
            // yaw by an exact 45° free of rounding, and keeps sprint alive — vanilla only sprints on forward.
            step = 0;
        } else {
            // Where the keys point in the world, as a yaw: the camera yaw turned by the input's own angle.
            // atan2(-sideways, forward) is the inverse of the rotation movementInputToVelocity applies.
            float intent = mc.player.getYaw() + (float) Math.toDegrees(Math.atan2(-current.x, current.y));
            step = Math.round(MathHelper.wrapDegrees(intent - yaw) / 45f) & 7;
        }

        inputManaged = true;
        return INPUTS[step];
    }

    // ── axis snapping ─────────────────────────────────────────────────────────

    /** Nearest cardinal yaw — south 0, west 90, north 180, east -90. */
    public static float snapYaw(float y) {
        int quadrant = Math.round(MathHelper.wrapDegrees(y) / 90f);
        return MathHelper.wrapDegrees(quadrant * 90f);
    }

    /** Nearest axis pitch — straight up -90, level 0, straight down 90. */
    public static float snapPitch(float p) {
        if (p < -45f) return -90f;
        if (p >  45f) return  90f;
        return 0f;
    }

    // The render-state "head yaw relative to body" field was renamed yawDegrees -> relativeHeadYaw in
    // 1.21.5. Resolve it once by trying both names so the shared mixin compiles/works on every version.
    private static java.lang.reflect.Field headYawField;
    private static boolean headYawResolved;

    // The movement input is written by MixinKeyboardInput, which ships one copy per version module
    // (v1_21_4 writes movementSideways/movementForward, 1.21.5+ writes movementVector). It used to be a
    // setForwardMovement() here that reflected on the Yarn field name — that resolves in dev but silently
    // no-ops in a shipped jar, where Minecraft is intermediary-mapped and loom does not remap the string.
    // Do not reintroduce name-based reflection over Minecraft members; split per version instead.

    /** Sets a LivingEntityRenderState's head-relative-yaw field (name varies by version) if present. */
    public static void setModelHeadYaw(Object renderState, float value) {
        if (!headYawResolved) {
            headYawResolved = true;
            for (String name : new String[]{"relativeHeadYaw", "yawDegrees"}) {
                try { headYawField = renderState.getClass().getField(name); break; }
                catch (NoSuchFieldException ignored) {}
            }
        }
        if (headYawField != null) {
            try { headYawField.setFloat(renderState, value); }
            catch (IllegalAccessException ignored) {}
        }
    }
}
