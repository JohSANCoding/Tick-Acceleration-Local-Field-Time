package localfieldtime.client.entity;

import localfieldtime.rate.StepClock;

/**
 * How an entity slower than the client ({@code rate < base}, in quarters) is drawn in one frame: the partial tick for
 * the renderer and, for a moving projectile, a shift along its velocity. Lag mode spreads the last step over the ticks
 * until the next one; lead mode draws a projectile ahead along its known next step, up to the first block. At
 * {@code rate >= base} drawing is vanilla's. Pure; the overloads without {@code base} assume a normal-speed client.
 */
public final class DrawRule {
    private static final int NORMAL = StepClock.QUARTERS_PER_STEP;

    private DrawRule() {
    }

    public static boolean slow(int rate) {
        return slow(rate, NORMAL);
    }

    public static boolean slow(int rate, int base) {
        return rate < base;
    }

    public static float lagPartial(int phaseAfter, int rate, boolean slowStepTaken, float pt) {
        return lagPartial(phaseAfter, rate, NORMAL, slowStepTaken, pt);
    }

    /**
     * Lag mode's partial tick, {@code min(1, (phaseAfter + rate * pt) / base)}. It is 1 until a step has been taken at
     * a slow rate, since a tick that was not slow spans movement that must not be drawn again.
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

    /** Lead mode's progress {@code g} through the next (or current) step, in steps. */
    private static float leadProgress(int phaseBefore, int rate, int base, float pt) {
        return (phaseBefore + rate * pt) / base;
    }

    public static float leadPartial(int phaseBefore, int rate, int steps, float pt) {
        return leadPartial(phaseBefore, rate, NORMAL, steps, pt);
    }

    /**
     * The partial tick of lead mode and of a still projectile: 1 on a tick with no step, otherwise {@code min(1, g)}.
     * A slow tick earns at most one step, so this never replays a fast tick's movement.
     */
    public static float leadPartial(int phaseBefore, int rate, int base, int steps, float pt) {
        if (!slow(rate, base)) {
            return pt;
        }
        return steps == 0 ? 1.0F : Math.min(1.0F, leadProgress(phaseBefore, rate, base, pt));
    }

    public static double leadShift(int phaseBefore, int rate, int steps, double limit, float pt) {
        return leadShift(phaseBefore, rate, NORMAL, steps, limit, pt);
    }

    /**
     * Lead mode's shift along the velocity, as a fraction of one step: {@code min(g, limit)} on a tick with no step,
     * otherwise 0; {@code limit} is the block-free fraction of the next step.
     */
    public static double leadShift(int phaseBefore, int rate, int base, int steps, double limit, float pt) {
        if (!slow(rate, base) || steps != 0) {
            return 0.0;
        }
        return Math.min(limit, leadProgress(phaseBefore, rate, base, pt));
    }

    /** Where point h lies on the step from f along v, as a clamped fraction 0 to 1; 1 for a zero velocity. */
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
