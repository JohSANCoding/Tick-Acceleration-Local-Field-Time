package localtime.client.text;

import java.math.BigDecimal;
import localtime.rate.Rates;

/**
 * Formats rates and distances for display (Local-Time.md, page 2, "Feedback"). Pure.
 *
 * <p>A rate in quarter-steps is shown as a multiplier: 1/4x and 1/2x as the glyphs {@code ¼} and {@code ½}, every
 * other rate as a plain decimal number without trailing zeros (2, 4, 8, 2.5, 0.75), followed by {@code ×}.
 */
public final class RateText {
    private RateText() {
    }

    /** The multiplier text, for example {@code "¼×"}, {@code "4×"} or {@code "2.5×"}. */
    public static String multiplier(int quarters) {
        if (quarters <= 0) {
            throw new IllegalArgumentException("rate must be positive: " + quarters);
        }
        return switch (quarters) {
            case 1 -> "¼×";
            case 2 -> "½×";
            default -> number(BigDecimal.valueOf(quarters).divide(BigDecimal.valueOf(Rates.QUARTERS_PER_STEP))) + "×";
        };
    }

    /** True when the rate is faster than normal speed. */
    public static boolean isFast(int quarters) {
        return quarters > Rates.NORMAL;
    }

    /** A distance or other value as a plain number without trailing zeros: 8, 8.5, 12.25. */
    public static String number(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("not finite: " + value);
        }
        return number(BigDecimal.valueOf(value));
    }

    private static String number(BigDecimal value) {
        if (value.signum() == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }
}
