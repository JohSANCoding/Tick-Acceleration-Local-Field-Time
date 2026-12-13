package localfieldtime.step.block;

import localfieldtime.rate.StepClock;

/**
 * The clock of one block-entity ticker inside a field: its quarter-step phase and a local time that starts at the game
 * time when the ticker enters a field and advances by one per step, so the k-th step of a tick sees
 * {@code base() + k - 1}. It is created at its field's phase and then keeps its own. Not saved; outside a field there
 * is no clock and the game time is read unchanged. Pure; not thread-safe.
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
