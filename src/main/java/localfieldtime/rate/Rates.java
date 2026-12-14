package localfieldtime.rate;

import java.math.BigDecimal;
import java.util.OptionalInt;

/**
 * Rate arithmetic with no Minecraft types. A rate is an integer number of quarter-steps per tick (1/4x = 1, normal =
 * 4, 8x = 32, 512x = 2048); only exact positive multiples of 0.25 are representable, and nothing is rounded.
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
     * Converts a decimal rate to quarter-steps; empty if it is not finite, not positive, not an exact multiple of 0.25
     * or too large. Never rounds.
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

    /** A rate as plain text for server messages: the multiplier without trailing zeros and "x" ("4x", "2.5x"). */
    public static String plainText(int quarters) {
        return BigDecimal.valueOf(quarters).divide(BigDecimal.valueOf(QUARTERS_PER_STEP)).stripTrailingZeros()
                .toPlainString() + "x";
    }

    /**
     * True when a field may run at {@code quarters}: positive, not normal speed, at most {@code maxRateQuarters} and
     * 512x, and at most 8x unless {@code experimentalEnabled}.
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
