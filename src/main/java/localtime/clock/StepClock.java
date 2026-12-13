package localtime.clock;

/**
 * The integer quarter-step accumulator from Local-Time.md, page 3, "Use one clock per target":
 *
 * <pre>
 * units = phase + rateInQuarters
 * steps = units div 4
 * phase = units mod 4
 * </pre>
 *
 * <p>The phase (0 to 3) is the fractional progress towards the next step, in quarters. It is carried between
 * ordinary ticks and across rate changes, so fractional progress is never lost. At normal speed (4 quarters)
 * every tick earns exactly one step and the phase is unchanged.
 *
 * <p>Two forms are provided. The static methods are pure and allocation-free, for callers that store the phase
 * themselves (for example in a primitive field or array). An instance holds one target's phase; it is meant to
 * be allocated once per target and then advanced once per ordinary tick, which does not allocate.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM. Not thread-safe.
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
     * Advances this clock by one ordinary tick at {@code rateQuarters} and returns the number of simulation steps
     * earned in that tick. The remainder is kept as the new phase.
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
     * Steps earned in one ordinary tick: {@code (phase + rateQuarters) div 4}. Computed without overflow for
     * every positive {@code int} rate.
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
