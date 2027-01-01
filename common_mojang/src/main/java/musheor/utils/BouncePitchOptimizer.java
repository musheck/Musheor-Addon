// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils;

/**
 * Picks the elytra-bounce pitch that maximises long-run horizontal speed, tick by tick.
 *
 * <h2>Why a fixed pitch is not optimal</h2>
 * While bouncing, the glide flag survives the ground contact on the client, so every tick runs
 * {@code LivingEntity#calcGlidingVelocity} and every landing is followed by a sprint-jump (+0.2 along yaw,
 * vy = 0.42). For pitch >= 0 and a constant yaw, the horizontal update of that code reduces to
 * <pre>  v' = 0.99 * (v + 0.9 * lift)          lift = -vy_mid * 0.1 * cos²(pitch)  when vy_mid < 0</pre>
 * plus the jump's 0.2 once per hop. Horizontal speed never feeds back into the vertical motion, so the
 * steady-state mean speed is exactly {@code 99 * (0.2 + 0.9 * Σlift) / hopTicks} — and the pitch only
 * decides the two terms of that ratio. A steep pitch lands sooner (more jumps), a flat one converts more of
 * the fall into speed. A fixed 72.4° is the best single compromise; changing it through the hop does
 * better: straight down (full gravity, no lift is possible while rising) on the way up, then flattening
 * out in the last ticks before touchdown where the fall is fastest.
 *
 * Because speed never enters the vertical dynamics, the best pitch for a given height and vertical
 * velocity is the same at 5 m/s as at 45 m/s — the policy is also optimal while speed is building up.
 *
 * <h2>How it is solved</h2>
 * Maximising a ratio is turned into an additive problem (Dinkelbach): per-tick reward
 * {@code 0.9 * lift - rate}, where {@code rate} is the best achievable mean boost per tick. Value iteration
 * over a (height above ground, vy) grid gives the value of every airborne state; at runtime
 * {@link #pitchFor} does an exact one-step lookahead over fine pitch steps against that table, so the
 * landing tick (the discontinuity that matters) is always decided with exact physics.
 *
 * Pure math, no Minecraft types: the solve runs on a background thread and takes well under a second.
 */
public final class BouncePitchOptimizer {

    // Vanilla constants as the game applies them (float literals widened to double).
    private static final double DRAG_H     = 0.99F;
    private static final double DRAG_V     = 0.98F;
    private static final double JUMP_BOOST = 0.2;
    /** Share of a tick's lift that survives calcGlidingVelocity's steering blend, which gives back 10% of it. */
    private static final double LIFT_KEPT  = 0.9;

    // Value grid. Heights above MAX_Y and speeds outside the range are only reached with pitches that are
    // far from optimal, so clamping there costs nothing in the region the policy actually flies.
    private static final double MAX_Y  = 2.5,  STEP_Y = 0.01;
    private static final double MIN_VY = -1.0, MAX_VY = 0.5, STEP_VY = 0.01;
    private static final int    NY  = (int) Math.round(MAX_Y / STEP_Y) + 1;
    private static final int    NVY = (int) Math.round((MAX_VY - MIN_VY) / STEP_VY) + 1;

    /** Coarse pitch set used while building the table; the runtime lookahead refines it. */
    private static final double SOLVE_PITCH_STEP = 2.0;
    private static final double RUN_PITCH_STEP   = 0.5;

    private final double gravity;
    private final double jumpVelocity;
    private final float[] value = new float[NY * NVY];
    private double rate;

    private BouncePitchOptimizer(double gravity, double jumpVelocity) {
        this.gravity      = gravity;
        this.jumpVelocity = jumpVelocity;
    }

    /**
     * Solves the policy for the given gravity (0.08 in vanilla) and jump velocity (0.42 in vanilla).
     * Expensive — call off the render/tick thread and keep the result.
     */
    public static BouncePitchOptimizer solve(double gravity, double jumpVelocity) {
        BouncePitchOptimizer opt = new BouncePitchOptimizer(gravity, jumpVelocity);
        opt.rate = opt.hopRate(72.4); // start from the best fixed pitch, then tighten
        for (int i = 0; i < 4; i++) {
            opt.valueIterate();
            double next = opt.simulatedRate();
            if (Math.abs(next - opt.rate) < 1e-7) { opt.rate = next; break; }
            opt.rate = next;
        }
        return opt;
    }

    public double gravity()      { return gravity; }
    public double jumpVelocity() { return jumpVelocity; }

    /** Mean speed (blocks/tick) this policy settles at on flat ground. */
    public double steadyStateSpeed() { return rate * DRAG_H / (1 - DRAG_H); }

    /**
     * The pitch to glide at this tick.
     *
     * @param heightAboveGround player Y minus the Y of the ground it bounces on
     * @param vy                current vertical velocity, read before this tick's movement
     * @param onGround          true when this tick starts with the sprint-jump
     */
    public float pitchFor(double heightAboveGround, double vy, boolean onGround) {
        double y = Math.max(0, heightAboveGround);
        if (onGround) { y = 0; vy = Math.max(jumpVelocity, vy); }

        double bestPitch = 90, bestScore = Double.NEGATIVE_INFINITY;
        for (double p = 90; p >= 0; p -= RUN_PITCH_STEP) {
            double score = lookahead(y, vy, cos2(p));
            if (score > bestScore) { bestScore = score; bestPitch = p; }
        }
        return (float) bestPitch;
    }

    // ── solver ──────────────────────────────────────────────────────────────

    private void valueIterate() {
        int actions = (int) Math.round(90 / SOLVE_PITCH_STEP) + 1;
        double[] cos2 = new double[actions];
        for (int a = 0; a < actions; a++) cos2[a] = cos2(90 - a * SOLVE_PITCH_STEP);
        float[] next = new float[value.length];
        for (int iter = 0; iter < 200; iter++) {
            double maxDelta = 0;
            for (int iy = 0; iy < NY; iy++) {
                double y = iy * STEP_Y;
                for (int iv = 0; iv < NVY; iv++) {
                    double vy = MIN_VY + iv * STEP_VY;
                    double best = Double.NEGATIVE_INFINITY;
                    for (int a = 0; a < actions; a++) {
                        double s = lookahead(y, vy, cos2[a]);
                        if (s > best) best = s;
                    }
                    int idx = iy * NVY + iv;
                    next[idx] = (float) best;
                    maxDelta = Math.max(maxDelta, Math.abs(best - value[idx]));
                }
            }
            System.arraycopy(next, 0, value, 0, value.length);
            if (maxDelta < 1e-7) break;
        }
    }

    /** Reward of gliding one tick at a pitch with cos² {@code h} from (y, vy), plus the value of where it leaves us. */
    private double lookahead(double y, double vy, double h) {
        double mid = vy + gravity * (-1.0 + h * 0.75);
        double lift = mid < 0 ? mid * -0.1 * h : 0;
        double vyNext = (mid + lift) * DRAG_V;
        double yNext = y + vyNext;

        double reward = LIFT_KEPT * lift - rate;
        if (yNext <= 0) return reward;        // touched down: the next hop starts from the same state
        return reward + valueAt(yNext, vyNext);
    }

    /** cos² of the pitch, with the pitch converted to radians in float the way calcGlidingVelocity does. */
    private static double cos2(double pitch) {
        double c = Math.cos((float) pitch * (float) (Math.PI / 180.0));
        return c * c;
    }

    private double valueAt(double y, double vy) {
        double fy = Math.min(Math.max(y / STEP_Y, 0), NY - 1.0001);
        double fv = Math.min(Math.max((vy - MIN_VY) / STEP_VY, 0), NVY - 1.0001);
        int iy = (int) fy, iv = (int) fv;
        double ty = fy - iy, tv = fv - iv;
        int i = iy * NVY + iv;
        double a = value[i]       + (value[i + 1]       - value[i])       * tv;
        double b = value[i + NVY] + (value[i + NVY + 1] - value[i + NVY]) * tv;
        return a + (b - a) * ty;
    }

    /** Mean boost per tick over one hop flown with the current table. */
    private double simulatedRate() {
        double y = 0, vy = 0, boost = JUMP_BOOST;
        boolean ground = true;
        for (int t = 1; t < 400; t++) {
            double p = pitchFor(y, vy, ground);
            if (ground) { vy = Math.max(jumpVelocity, vy); ground = false; }
            double[] s = glide(vy, p);
            vy = s[0];
            boost += LIFT_KEPT * s[1];
            y += vy;
            if (y <= 0) return boost / t;
        }
        return rate;
    }

    /** Mean boost per tick over one hop at a fixed pitch. */
    private double hopRate(double pitch) {
        double y = 0, vy = jumpVelocity, boost = JUMP_BOOST;
        for (int t = 1; t < 400; t++) {
            double[] s = glide(vy, pitch);
            vy = s[0];
            boost += LIFT_KEPT * s[1];
            y += vy;
            if (y <= 0) return boost / t;
        }
        return 0;
    }

    /** Vertical half of calcGlidingVelocity for pitch >= 0: returns {new vy, lift}. */
    private double[] glide(double vy, double pitch) {
        double h = cos2(pitch);
        double mid = vy + gravity * (-1.0 + h * 0.75);
        double lift = mid < 0 ? mid * -0.1 * h : 0;
        return new double[] { (mid + lift) * DRAG_V, lift };
    }
}
