package localtime.client.entity;

import localtime.clock.StepClock;

/**
 * How a governed entity is drawn in one frame (unit W6a, rule C4): the partial tick passed to the renderer and, in lead
 * mode, how far along its velocity the drawn position is shifted. {@code pt} is the frame's ordinary partial tick (0 to
 * 1), {@code rate} the governing field's rate in quarters, {@code phaseBefore} and {@code phaseAfter} the entity's
 * phase before and after this client tick's advance, and {@code steps} the steps the clock earned this client tick.
 *
 * <ul>
 *   <li><b>Lag mode</b> (every governed entity that is not a projectile): partial
 *       {@code min(1, (phaseAfter + rate * pt) / 4)}, so the last step taken is spread over the ticks until the next
 *       one; partial 1 until the entity has taken its first step at a slow rate, counted from its first governed tick and
 *       again from every tick at a normal or fast rate (whose movement the old-position fields span and which must
 *       not be drawn again). The phase is kept across these changes.</li>
 *   <li><b>Lead mode</b> (a moving projectile): {@code g = (phaseBefore + rate * pt) / 4}. On a tick with no step the
 *       partial is 1 and the drawn position is shifted by {@code velocity * min(g, limit)}, where {@code limit} is the
 *       fraction of the next step that is free of blocks. On a tick with a step the partial is {@code min(1, g)} and
 *       there is no shift. Lead mode never interpolates across more than one slow step (a slow tick earns at most one),
 *       so it cannot replay a fast tick's movement; with a phase kept from a fast rate it starts ahead by
 *       {@code phase / 4} of a step, never behind.</li>
 *   <li><b>Still projectile</b> (stuck in the ground or without velocity): partial 1 on a tick with no step, as lead
 *       mode on a tick with a step, never shifted.</li>
 *   <li>At {@code rate >= 4} the partial is {@code pt} and nothing is shifted.</li>
 * </ul>
 *
 * <p>No Minecraft types, so this is testable on a plain JVM.
 */
public final class DrawRule {
    private DrawRule() {
    }

    /** Whether drawing is changed at this rate: only below normal speed. */
    public static boolean slow(int rate) {
        return rate < StepClock.QUARTERS_PER_STEP;
    }

    /**
     * Lag mode's partial tick. {@code slowStepTaken}: whether the entity has taken a step at a slow rate since it was
     * first governed or last at a normal or fast rate; until then the partial is 1.
     */
    public static float lagPartial(int phaseAfter, int rate, boolean slowStepTaken, float pt) {
        if (!slow(rate)) {
            return pt;
        }
        if (!slowStepTaken) {
            return 1.0F;
        }
        return Math.min(1.0F, (phaseAfter + rate * pt) / StepClock.QUARTERS_PER_STEP);
    }

    /** Lead mode's progress {@code g} through the next (or current) step, in steps. */
    public static float leadProgress(int phaseBefore, int rate, float pt) {
        return (phaseBefore + rate * pt) / StepClock.QUARTERS_PER_STEP;
    }

    /** The partial tick of lead mode and of a still projectile. */
    public static float leadPartial(int phaseBefore, int rate, int steps, float pt) {
        if (!slow(rate)) {
            return pt;
        }
        return steps == 0 ? 1.0F : Math.min(1.0F, leadProgress(phaseBefore, rate, pt));
    }

    /**
     * Lead mode's shift along the velocity, as a fraction of one step: {@code min(g, limit)} on a tick with no step,
     * otherwise 0.
     */
    public static double leadShift(int phaseBefore, int rate, int steps, double limit, float pt) {
        if (!slow(rate) || steps != 0) {
            return 0.0;
        }
        return Math.min(limit, leadProgress(phaseBefore, rate, pt));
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
