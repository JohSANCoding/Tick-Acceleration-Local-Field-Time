package localtime.rate;

import java.util.OptionalInt;

/**
 * Pure helpers for field rates. No Minecraft or NeoForge types, so this is testable on a plain JVM.
 *
 * <p>Rates are represented internally as integer quarter-steps per ordinary tick: normal speed is 4,
 * 1/4x is 1, 4x is 16, 8x is 32 and 512x is 2048. Only exact positive multiples of 0.25 are representable.
 */
public final class Rates {
    /** Quarter-steps in one ordinary step. */
    public static final int QUARTERS_PER_STEP = 4;
    /** Normal speed (1x). This is "off", never a preset. */
    public static final int NORMAL = 4;
    /** 8x: the highest rate allowed without the experimental opt-in. */
    public static final int STANDARD_LIMIT = 32;
    /** 512x: the highest rate ever allowed, even with the experimental opt-in. */
    public static final int HARD_LIMIT = 2048;

    private Rates() {
    }

    /**
     * Converts a decimal rate to quarter-steps.
     *
     * @return the rate in quarters, or empty if the rate is not finite, not positive, not an exact
     *         multiple of 0.25, or too large to represent. Never rounds.
     */
    public static OptionalInt toQuarters(double rate) {
        if (!Double.isFinite(rate) || rate <= 0.0) {
            return OptionalInt.empty();
        }
        double quarters = rate * QUARTERS_PER_STEP; // exact: multiplying by a power of two
        if (quarters != Math.rint(quarters) || quarters > Integer.MAX_VALUE) {
            return OptionalInt.empty();
        }
        return OptionalInt.of((int) quarters);
    }

    /** Converts quarter-steps back to a decimal rate, for display. */
    public static double toRate(int quarters) {
        return quarters / (double) QUARTERS_PER_STEP;
    }

    /**
     * True when a field may run at {@code quarters} under the given settings.
     *
     * <p>False for normal speed (4), for non-positive values, above {@code maxRateQuarters}, above 8x (32)
     * unless {@code experimentalEnabled}, and above 512x (2048) always.
     */
    public static boolean isAllowed(int quarters, int maxRateQuarters, boolean experimentalEnabled) {
        if (quarters <= 0 || quarters == NORMAL) {
            return false;
        }
        if (quarters > maxRateQuarters || quarters > HARD_LIMIT) {
            return false;
        }
        return quarters <= STANDARD_LIMIT || experimentalEnabled;
    }

    /**
     * True when {@code rate} is a valid configured rate value: an exact positive multiple of 0.25,
     * at most 512x, and not normal speed.
     */
    public static boolean isValidPresetRate(double rate) {
        OptionalInt q = toQuarters(rate);
        return q.isPresent() && q.getAsInt() != NORMAL && q.getAsInt() <= HARD_LIMIT;
    }
}
