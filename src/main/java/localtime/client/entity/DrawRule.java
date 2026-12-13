package localtime.client.entity;

import localtime.clock.StepClock;

/**
 * How a governed entity is drawn in one frame (unit W6a, rule C4, made relative to the client's clock by unit W3b,
 * rule C2): the partial tick passed to the renderer and, in lead mode, how far along its velocity the drawn position is
 * shifted. {@code pt} is the frame's ordinary partial tick (0 to 1), {@code rate} the entity's rate in quarters,
 * {@code base} the client's rate in quarters ({@code clientRate}: one client tick is one step of the local player, 4
 * when no field covers it), {@code phaseBefore} and {@code phaseAfter} the entity's phase before and after this client
 * tick's advance (0 to {@code base - 1}), and {@code steps} the steps the clock earned this client tick. The methods
 * without {@code base} are the same at {@code base == 4}.
 *
 * <ul>
 *   <li><b>Slow</b> means {@code rate < base}: the entity takes fewer steps than the client takes ticks.</li>
 *   <li><b>Lag mode</b> (every governed entity that is not a projectile): partial
 *       {@code min(1, (phaseAfter + rate * pt) / base)}, so the last step taken is spread over the ticks until the
 *       next one; partial 1 until the entity has taken its first step at a slow rate, counted from its first governed
 *       tick and again from every tick at a rate that is not slow (whose movement the old-position fields span and
 *       which must not be drawn again). The phase is kept across these changes.</li>
 *   <li><b>Lead mode</b> (a moving projectile): {@code g = (phaseBefore + rate * pt) / base}. On a tick with no step
 *       the partial is 1 and the drawn position is shifted by {@code velocity * min(g, limit)}, where {@code limit} is
 *       the fraction of the next step that is free of blocks. On a tick with a step the partial is {@code min(1, g)} and
 *       there is no shift. Lead mode never interpolates across more than one slow step (a slow tick earns at most one),
 *       so it cannot replay a fast tick's movement; with a phase kept from a fast rate it starts ahead by
 *       {@code phase / base} of a step, never behind.</li>
 *   <li><b>Still projectile</b> (stuck in the ground or without velocity): partial 1 on a tick with no step, as lead
 *       mode on a tick with a step, never shifted.</li>
 *   <li>At {@code rate >= base} the partial is {@code pt} and nothing is shifted.</li>
 * </ul>
 *
 * <p>No Minecraft types, so this is testable on a plain JVM.
 */
public final class DrawRule {
    private static final int NORMAL = StepClock.QUARTERS_PER_STEP;

    private DrawRule() {
    }

    /** Whether drawing is changed at this rate with the client at normal speed: only below normal speed. */
    public static boolean slow(int rate) {
        return slow(rate, NORMAL);
    }

    /** Whether drawing is changed: the entity's rate is below the client's. */
    public static boolean slow(int rate, int base) {
        return rate < base;
    }

    /** {@link #lagPartial(int, int, int, boolean, float)} with the client at normal speed. */
    public static float lagPartial(int phaseAfter, int rate, boolean slowStepTaken, float pt) {
        return lagPartial(phaseAfter, rate, NORMAL, slowStepTaken, pt);
    }

    /**
     * Lag mode's partial tick. {@code slowStepTaken}: whether the entity has taken a step at a slow rate since it was
     * first governed or last at a rate that is not slow; until then the partial is 1.
     */
    public static float lagPartial(int phaseAfter, int rate, int base, boolean slowStepTaken, float pt) {
        if (!slow(rate, base)) {
            return pt;
        }
        if (!slowStepTaken) {
            return 1.0F;
        }
        return Math.min(1.0F, (phaseAfter + rate * pt) / base);
    }

    /** {@link #leadProgress(int, int, int, float)} with the client at normal speed. */
    public static float leadProgress(int phaseBefore, int rate, float pt) {
        return leadProgress(phaseBefore, rate, NORMAL, pt);
    }

    /** Lead mode's progress {@code g} through the next (or current) step, in steps. */
    public static float leadProgress(int phaseBefore, int rate, int base, float pt) {
        return (phaseBefore + rate * pt) / base;
    }

    /** {@link #leadPartial(int, int, int, int, float)} with the client at normal speed. */
    public static float leadPartial(int phaseBefore, int rate, int steps, float pt) {
        return leadPartial(phaseBefore, rate, NORMAL, steps, pt);
    }

    /** The partial tick of lead mode and of a still projectile. */
    public static float leadPartial(int phaseBefore, int rate, int base, int steps, float pt) {
        if (!slow(rate, base)) {
            return pt;
        }
        return steps == 0 ? 1.0F : Math.min(1.0F, leadProgress(phaseBefore, rate, base, pt));
    }

    /** {@link #leadShift(int, int, int, int, double, float)} with the client at normal speed. */
    public static double leadShift(int phaseBefore, int rate, int steps, double limit, float pt) {
        return leadShift(phaseBefore, rate, NORMAL, steps, limit, pt);
    }

    /**
     * Lead mode's shift along the velocity, as a fraction of one step: {@code min(g, limit)} on a tick with no step,
     * otherwise 0.
     */
    public static double leadShift(int phaseBefore, int rate, int base, int steps, double limit, float pt) {
        if (!slow(rate, base) || steps != 0) {
            return 0.0;
        }
        return Math.min(limit, leadProgress(phaseBefore, rate, base, pt));
    }

    /**
     * Where the point ({@code hx, hy, hz}) lies on the step from ({@code fx, fy, fz}) along ({@code vx, vy, vz}), as a
     * fraction 0 to 1 of the step (projection, clamped). 1 for a zero velocity.
     */
    public static double fractionAlong(double fx, double fy, double fz, double vx, double vy, double vz,
            double hx, double hy, double hz) {
        double vv = vx * vx + vy * vy + vz * vz;
        if (vv == 0.0) {
            return 1.0;
        }
        double t = ((hx - fx) * vx + (hy - fy) * vy + (hz - fz) * vz) / vv;
        return Math.max(0.0, Math.min(1.0, t));
    }
}
