package localfieldtime.time;

import localfieldtime.rate.StepClock;

/**
 * The {@link StepClock} accumulator measured against a clock of {@code base} quarters per tick (the client, whose tick
 * is one local step of the local player): {@code steps = (phase + rate) div base}, {@code phase = (phase + rate) mod
 * base}. With base 4 it is exactly {@link StepClock}. A change of base converts the phase, keeping the fraction of a
 * step already accumulated. Pure; not thread-safe.
 */
public final class RelativeClock {
    private int phase;
    private int base = StepClock.QUARTERS_PER_STEP;

    /**
     * Advances by one tick of a clock of {@code base} quarters at {@code rate} quarters and returns the steps earned.
     * A change of {@code base} first converts the phase to the new base ({@link #convertPhase}).
     *
     * @throws IllegalArgumentException if {@code rate} or {@code base} is not positive
     */
    public int advance(int rate, int base) {
        if (base != this.base) {
            phase = convertPhase(phase, this.base, base);
            this.base = base;
        }
        int steps = steps(phase, rate, base);
        phase = nextPhase(phase, rate, base);
        return steps;
    }

    /** The current phase, 0 to {@link #base()} - 1. */
    public int phase() {
        return phase;
    }

    public int base() {
        return base;
    }

    /** Back to phase 0 against the normal base. */
    public void reset() {
        phase = 0;
        base = StepClock.QUARTERS_PER_STEP;
    }

    /**
     * A phase measured against {@code oldBase} carried over to {@code newBase}, keeping the fraction of a step already
     * accumulated: {@code floor(phase * newBase / oldBase)}, so never ahead of the old fraction, and exact when
     * {@code newBase} is a multiple of {@code oldBase}.
     *
     * @throws IllegalArgumentException if a base is not positive or {@code phase} is not 0 to {@code oldBase - 1}
     */
    public static int convertPhase(int phase, int oldBase, int newBase) {
        checkPositive(oldBase, "base");
        checkPositive(newBase, "base");
        if (phase < 0 || phase >= oldBase) {
            throw new IllegalArgumentException("phase must be 0 to " + (oldBase - 1) + ": " + phase);
        }
        return (int) ((long) phase * newBase / oldBase);
    }

    /**
     * Steps earned in one tick: {@code (phase + rate) div base}, computed without overflow.
     *
     * @throws IllegalArgumentException if {@code base} or {@code rate} is not positive or {@code phase} is not 0 to
     *     {@code base - 1}
     */
    public static int steps(int phase, int rate, int base) {
        check(phase, rate, base);
        return rate / base + (phase + rate % base) / base;
    }

    /** The phase after one tick: {@code (phase + rate) mod base}. Same argument checks as {@link #steps}. */
    public static int nextPhase(int phase, int rate, int base) {
        check(phase, rate, base);
        return (int) (((long) phase + rate % base) % base);
    }

    private static void check(int phase, int rate, int base) {
        checkPositive(base, "base");
        checkPositive(rate, "rate");
        if (phase < 0 || phase >= base) {
            throw new IllegalArgumentException("phase must be 0 to " + (base - 1) + ": " + phase);
        }
    }

    private static void checkPositive(int value, String what) {
        if (value <= 0) {
            throw new IllegalArgumentException(what + " in quarters must be positive: " + value);
        }
    }

    @Override
    public String toString() {
        return "RelativeClock[phase=" + phase + ", base=" + base + "]";
    }
}
