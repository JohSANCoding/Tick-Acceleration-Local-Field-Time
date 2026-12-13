package localtime.step.block;

import localtime.clock.StepClock;
import localtime.step.FieldClocks;

/**
 * The clock of one block-entity ticker inside a field: its quarter-step phase (Local-Time.md, page 3) plus a local
 * elapsed counter (page 4, "adapt that specific read to a local elapsed counter").
 *
 * <p><b>Local time.</b> The ticker's {@code k}-th step of an outer tick sees local time {@code base() + k - 1}. The
 * counter starts at the level's game time when the clock is created (the ticker enters a field) and then advances by
 * exactly one per simulation step, so 80 steps at 1/4x cover 80 local ticks spread over 320 outer ticks, and four
 * steps in one outer tick see four consecutive local ticks. While the ticker is outside every field it has no clock
 * and reads the game time unchanged, so outside a field local time and game time are the same value.
 *
 * <p><b>Starting phase.</b> {@link BlockEntityStepper} creates a ticker's clock at the phase its governing field had
 * before the current tick's advance ({@link FieldClocks#phaseBefore}), so tickers in one field share a phase however
 * far apart they entered it (W4a, finding F1). From then on the phase is the ticker's own.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM. Not thread-safe.
 */
public final class TickerClock {
    private int phase;
    private long base;
    private long next;
    private boolean started;

    /** A clock at phase 0. */
    public TickerClock() {
    }

    /**
     * A clock starting at {@code phase}.
     *
     * @throws IllegalArgumentException if {@code phase} is not 0 to 3
     */
    public TickerClock(int phase) {
        if (phase < 0 || phase >= StepClock.QUARTERS_PER_STEP) {
            throw new IllegalArgumentException("phase must be 0 to 3: " + phase);
        }
        this.phase = phase;
    }

    /**
     * Advances the clock by one outer tick at {@code rateQuarters} and returns the steps earned in that tick.
     * {@link #base()} is then the local time of the first of those steps.
     *
     * @param gameTime the level's game time now; read only on the first call, to start the local counter there
     * @throws IllegalArgumentException if {@code rateQuarters} is not positive; the clock is then unchanged
     */
    public int advance(int rateQuarters, long gameTime) {
        int steps = StepClock.steps(phase, rateQuarters);
        phase = StepClock.nextPhase(phase, rateQuarters);
        if (!started) {
            next = gameTime;
            started = true;
        }
        base = next;
        next = base + steps;
        return steps;
    }

    /** Phase (0 to 3) after the last {@link #advance}. */
    public int phase() {
        return phase;
    }

    /** Local time of the first step earned by the last {@link #advance}. */
    public long base() {
        return base;
    }

    /** Local time the next step will see. */
    public long next() {
        return next;
    }

    @Override
    public String toString() {
        return "TickerClock[phase=" + phase + ", base=" + base + ", next=" + next + "]";
    }
}
