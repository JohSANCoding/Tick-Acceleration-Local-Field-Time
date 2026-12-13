package localfieldtime.rate;

/**
 * The quarter-step accumulator of one target: {@code steps = (phase + rate) div 4}, {@code phase = (phase + rate) mod
 * 4}, the phase carried across ticks and rate changes (see ARCHITECTURE.md, section 2). The static methods serve
 * callers that store the phase themselves; an instance holds one target's phase. No Minecraft types; not thread-safe.
 */
public final class StepClock {
    /** Quarter-steps in one simulation step. */
    public static final int QUARTERS_PER_STEP = 4;

    private int phase;

    /** A clock at phase 0. */
    public StepClock() {
    }

    /**
     * A clock starting at the given phase.
     *
     * @throws IllegalArgumentException if {@code phase} is not 0 to 3
     */
    public StepClock(int phase) {
        checkPhase(phase);
        this.phase = phase;
    }

    /**
     * Advances one tick at {@code rateQuarters} and returns the steps earned; the remainder becomes the phase.
     *
     * @throws IllegalArgumentException if {@code rateQuarters} is not positive; the phase is then unchanged
     */
    public int advance(int rateQuarters) {
        int steps = steps(phase, rateQuarters);
        phase = nextPhase(phase, rateQuarters);
        return steps;
    }

    /** The current phase, 0 to 3. */
    public int phase() {
        return phase;
    }

    /** Discards fractional progress (phase back to 0), for example when the target is removed or unloaded. */
    public void reset() {
        phase = 0;
    }

    /**
     * Steps earned in one tick: {@code (phase + rateQuarters) div 4}, without overflow for every positive rate.
     *
     * @throws IllegalArgumentException if {@code phase} is not 0 to 3 or {@code rateQuarters} is not positive
     */
    public static int steps(int phase, int rateQuarters) {
        checkPhase(phase);
        checkRate(rateQuarters);
        return rateQuarters / QUARTERS_PER_STEP + (phase + rateQuarters % QUARTERS_PER_STEP) / QUARTERS_PER_STEP;
    }

    /**
     * The phase after one ordinary tick: {@code (phase + rateQuarters) mod 4}.
     *
     * @throws IllegalArgumentException if {@code phase} is not 0 to 3 or {@code rateQuarters} is not positive
     */
    public static int nextPhase(int phase, int rateQuarters) {
        checkPhase(phase);
        checkRate(rateQuarters);
        return (phase + rateQuarters % QUARTERS_PER_STEP) % QUARTERS_PER_STEP;
    }

    private static void checkPhase(int phase) {
        if (phase < 0 || phase >= QUARTERS_PER_STEP) {
            throw new IllegalArgumentException("phase must be 0 to 3: " + phase);
        }
    }

    private static void checkRate(int rateQuarters) {
        if (rateQuarters <= 0) {
            throw new IllegalArgumentException("rate in quarters must be positive: " + rateQuarters);
        }
    }

    @Override
    public String toString() {
        return "StepClock[phase=" + phase + "]";
    }
}
