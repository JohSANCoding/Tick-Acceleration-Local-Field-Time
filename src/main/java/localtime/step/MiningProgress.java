package localtime.step;

/**
 * The server-side progress of one block break, accumulated one sample per mining-clock step (unit W3d, rules M1 to
 * M5). {@code ServerPlayerGameMode} keeps one for its active break and one for its delayed break, through
 * {@code localtime.mixin.ServerPlayerGameModeMixin}.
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
 * <p>Not tracked (the initial state, and after {@link #reset}) means the break is on vanilla's formula; the owner then
 * uses vanilla's value unchanged. Pure: no Minecraft types. Server thread only.
 */
public final class MiningProgress {
    /** Vanilla's acceptance threshold of a finished break at STOP. */
    public static final float STOP_THRESHOLD = 0.7F;
    /** Vanilla's completion threshold of a delayed break. */
    public static final float COMPLETE_THRESHOLD = 1.0F;

    private boolean tracked;
    private float base;
    private float runSample;
    private int runCount;

    /** Forgets the break: not tracked, value 0. */
    public void reset() {
        tracked = false;
        base = 0.0F;
        runSample = 0.0F;
        runCount = 0;
    }

    /** Starts a tracked break with the one sample START takes (vanilla's {@code + 1}). */
    public void seed(float sample) {
        startFrom(sample, 1);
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

    /** Adds one step's sample. */
    public void add(float sample) {
        if (runCount > 0 && sample == runSample) {
            runCount++;
        } else {
            base = value();
            runSample = sample;
            runCount = 1;
        }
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
        base = other.base;
        runSample = other.runSample;
        runCount = other.runCount;
    }

    @Override
    public String toString() {
        return "MiningProgress[" + (tracked ? "tracked, " : "vanilla, ") + value() + " = " + base + " + " + runSample
                + " x " + runCount + "]";
    }
}
