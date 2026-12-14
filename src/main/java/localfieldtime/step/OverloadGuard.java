package localfieldtime.step;

import java.util.Locale;

/**
 * The overload window of one level: the time spent in its extra rounds in each of the last {@link #WINDOW} ticks. It
 * trips when the window is full and the average exceeds the budget, then clears, so the next trip needs another full
 * window. A budget of 0 or less disables it. Pure.
 */
public final class OverloadGuard {
    /** Ticks in the window (2 seconds at 20 ticks per second). */
    public static final int WINDOW = 40;

    /** The chat message sent to each owner whose field was switched off. Args: average ms, budget ms. */
    public static final String MESSAGE_KEY = "localfieldtime.overload.switched_off";
    /** English text of {@link #MESSAGE_KEY}, also used as the fallback for a client without the mod's language file. */
    public static final String MESSAGE_FALLBACK = "Local Field Time: fields in this dimension were switched off. "
            + "Their extra"
            + " steps took %1$s ms per tick on average (limit %2$s ms).";
    /** The chat message sent to each owner whose field was slowed by one preset. Args: average ms, budget ms, rate. */
    public static final String SLOWED_MESSAGE_KEY = "localfieldtime.overload.slowed";
    /** English text of {@link #SLOWED_MESSAGE_KEY}, also the fallback for a client without the language file. */
    public static final String SLOWED_MESSAGE_FALLBACK = "Local Field Time: your field was slowed to %3$s. The fields'"
            + " extra steps took %1$s ms per tick on average (limit %2$s ms).";

    private final long[] ring = new long[WINDOW];
    private int size;
    private int next;
    private long sum;
    private int trips;
    private long lastTripAverage = -1;

    /**
     * Adds one tick's extra-round time ({@code nanos}; negative counts as 0) and checks the window against
     * {@code budgetNanos}. Returns the window's average in nanoseconds if this tick trips the guard (the window is then
     * cleared), otherwise -1.
     */
    public long record(long nanos, long budgetNanos) {
        long sample = Math.max(0L, nanos);
        if (size == WINDOW) {
            sum -= ring[next];
        } else {
            size++;
        }
        ring[next] = sample;
        sum += sample;
        next = (next + 1) % WINDOW;
        if (budgetNanos <= 0 || size < WINDOW) {
            return -1;
        }
        // Average > budget <=> sum > budget * WINDOW; saturate so a huge budget never overflows.
        long limit = budgetNanos > Long.MAX_VALUE / WINDOW ? Long.MAX_VALUE : budgetNanos * WINDOW;
        if (sum <= limit) {
            return -1;
        }
        long average = sum / WINDOW;
        trips++;
        lastTripAverage = average;
        clear();
        return average;
    }

    /** Empties the window. The trip count is kept. */
    public void clear() {
        size = 0;
        next = 0;
        sum = 0;
    }

    /** Ticks currently in the window (0 to {@link #WINDOW}). */
    public int size() {
        return size;
    }

    /** Sum of the window's samples in nanoseconds. */
    public long sum() {
        return sum;
    }

    public int trips() {
        return trips;
    }

    /** The average (nanoseconds) of the last trip, or -1 if it never tripped. */
    public long lastTripAverage() {
        return lastTripAverage;
    }

    /** Nanoseconds as milliseconds with one decimal, for the message and the log ({@code 41300000} gives "41.3"). */
    public static String millisOneDecimal(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }
}
