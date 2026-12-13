package localtime.step.player;

/**
 * The server-side progress of one block break, accumulated one sample per mining-clock step (unit W3d, rules M1 to
 * M5). {@code ServerPlayerGameMode} keeps one for its active break and one for its delayed break, through
 * {@code localtime.mixin.player.ServerPlayerGameModeMixin}.
 *
 * <p><b>Vanilla.</b> START records {@code destroyProgressStart = gameTicks}; each {@code tick()} increments
 * {@code gameTicks}; progress is {@code sample * (float) (gameTicks - start + 1)}, where {@code sample} is
 * {@code getDestroyProgress(...)} at that moment: the whole break is priced at the current speed. Here a tracked break
 * instead adds the sample of each step to its total, so a speed change in the middle of a break (leaving the ground,
 * an effect running out, a tool switch) is priced per step.
 *
 * <p><b>Exact at constant speed.</b> The total is kept as a closed part ({@code base}) plus a run of equal samples
 * ({@code runSample} times {@code runCount}). While every sample is equal, {@code base} is 0 and the value is
 * {@code runSample * (float) runCount}: bit for bit vanilla's product, so a break whose speed never changes passes
 * vanilla's thresholds (0.7 at STOP, 1.0 for a delayed break) at exactly the same step. When a sample differs from the
 * run, the run is closed into {@code base} and a new run starts.
 *
 * <p><b>Block and clock (review fixes B and D).</b> A tracked break remembers the block type it was tracked on; its
 * owner drops it ({@link #abandon}) as soon as another block type is at the position, and an abandoned break stays on
 * vanilla's formula until the next START. It also remembers the mining clock of its last counted sample, so a clock
 * call adds at most one sample to it ({@link #addStep}). Every clock call samples every tracked break at that call's
 * speed: the owner samples an active break itself on the calls on which vanilla visits only a pending delayed break
 * (review round 2), so nothing is credited later at another speed.
 *
 * <p>Not tracked (the initial state, and after {@link #reset}) means the break is on vanilla's formula; the owner then
 * uses vanilla's value unchanged. Pure: no Minecraft types. Server thread only.
 */
public final class MiningProgress {
    /** Vanilla's acceptance threshold of a finished break at STOP. */
    public static final float STOP_THRESHOLD = 0.7F;
    /** Vanilla's completion threshold of a delayed break. */
    public static final float COMPLETE_THRESHOLD = 1.0F;

    private boolean tracked;
    /** Review fix B: the break was dropped (its block was replaced); it stays on vanilla's formula until it ends. */
    private boolean abandoned;
    private float base;
    private float runSample;
    private int runCount;
    /** The block type the break was tracked on (an identity token; review fix B). */
    private Object block;
    /** The mining clock ({@code gameTicks}) at the last sample counted: one sample per clock call. */
    private int lastTick;

    /** Forgets the break: not tracked, not abandoned, value 0. */
    public void reset() {
        tracked = false;
        abandoned = false;
        base = 0.0F;
        runSample = 0.0F;
        runCount = 0;
        block = null;
        lastTick = 0;
    }

    /** Starts a tracked break with the one sample START takes (vanilla's {@code + 1}). */
    public void seed(float sample) {
        startFrom(sample, 1);
    }

    /**
     * Starts a tracked break on {@code block} with the one sample START takes, at mining clock {@code tick}. Does
     * nothing if the break was abandoned.
     */
    public void seed(float sample, int tick, Object block) {
        startFrom(sample, 1, tick, block);
    }

    /**
     * Starts tracking a break that so far followed vanilla's formula: its value becomes {@code count} samples of
     * {@code sample}, which is exactly vanilla's {@code sample * (float) count} at this moment.
     */
    public void startFrom(float sample, int count) {
        tracked = true;
        base = 0.0F;
        runSample = sample;
        runCount = count;
    }

    /**
     * As {@link #startFrom(float, int)}, on {@code block}, at mining clock {@code tick}; does nothing (and returns
     * false) if the break was abandoned (fix B: never re-seeded with credit from its old start).
     */
    public boolean startFrom(float sample, int count, int tick, Object block) {
        if (abandoned) {
            return false;
        }
        startFrom(sample, count);
        this.block = block;
        this.lastTick = tick;
        return true;
    }

    /** Adds one step's sample. */
    public void add(float sample) {
        addSamples(sample, 1);
    }

    /** Adds {@code n} (0 or more) samples of {@code sample}. */
    private void addSamples(float sample, int n) {
        if (n <= 0) {
            return;
        }
        if (runCount > 0 && sample == runSample) {
            runCount += n;
        } else {
            base = value();
            runSample = sample;
            runCount = n;
        }
    }

    /**
     * The sample of the mining-clock call that has just made the clock {@code tick}, priced at {@code sample}. A second
     * sample for the same call is ignored (one sample per call per break).
     *
     * @return whether the sample was added
     */
    public boolean addStep(float sample, int tick) {
        if (tick == lastTick) {
            return false;
        }
        add(sample);
        lastTick = tick;
        return true;
    }

    /**
     * Review fix B: drops the tracking of this break for good: from now on it is on vanilla's formula until a new START
     * ({@link #reset}).
     */
    public void abandon() {
        tracked = false;
        abandoned = true;
        block = null;
    }

    /** Whether the break was abandoned ({@link #abandon}). */
    public boolean isAbandoned() {
        return abandoned;
    }

    /** Whether the break is tracked on exactly {@code block} (identity). */
    public boolean isOn(Object block) {
        return tracked && this.block == block;
    }

    /** Whether the break is tracked (on this accumulator rather than vanilla's formula). */
    public boolean isTracked() {
        return tracked;
    }

    /** The accumulated progress. */
    public float value() {
        return runCount == 0 ? base : base + runSample * (float) runCount;
    }

    /** The progress if {@code extra} more samples of {@code sample} were added; changes nothing. */
    public float valueWith(float sample, int extra) {
        if (extra <= 0) {
            return value();
        }
        if (runCount > 0 && sample == runSample) {
            return base + runSample * (float) (runCount + extra);
        }
        return value() + sample * (float) extra;
    }

    /** Makes this a copy of {@code other} (the hand-over from an active break to the delayed one). */
    public void copyFrom(MiningProgress other) {
        tracked = other.tracked;
        abandoned = other.abandoned;
        base = other.base;
        runSample = other.runSample;
        runCount = other.runCount;
        block = other.block;
        lastTick = other.lastTick;
    }

    @Override
    public String toString() {
        return "MiningProgress[" + (tracked ? "tracked, " : abandoned ? "abandoned, " : "vanilla, ") + value() + " = " + base + " + " + runSample
                + " x " + runCount + "]";
    }
}
