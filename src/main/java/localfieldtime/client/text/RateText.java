package localfieldtime.client.text;

import java.math.BigDecimal;
import localfieldtime.rate.Rates;

/**
 * Formats rates and distances for display. Pure. A rate is shown as a multiplier: 1/4x and 1/2x as {@code ¼} and
 * {@code ½}, every other rate as a decimal without trailing zeros (2, 2.5, 0.75), followed by {@code ×}.
 */
public final class RateText {
    private RateText() {
    }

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
