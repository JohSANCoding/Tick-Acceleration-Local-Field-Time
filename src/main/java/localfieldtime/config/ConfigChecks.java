package localfieldtime.config;

/** Validation predicates for config values, with no Minecraft types so they are unit-tested. */
public final class ConfigChecks {
    /** Largest bound magnitude, 2^53, up to which every {@code long} converts to {@code double} exactly. */
    public static final long MAX_EXACT_BOUND = 1L << 53;

    private ConfigChecks() {
    }

    /**
     * True when {@code value} is a {@link Number} holding a whole number from {@code min} to {@code max}. A TOML float
     * counts only when whole ({@code 8.0}); {@code 8.9} is rejected, not truncated. Floats are compared as
     * {@code double}, exact only up to {@link #MAX_EXACT_BOUND}, so larger bounds are refused.
     *
     * @throws IllegalArgumentException if {@code min} or {@code max} exceeds 2^53 in magnitude, or {@code min > max}
     */
    public static boolean isWholeInRange(Object value, long min, long max) {
        if (min < -MAX_EXACT_BOUND || min > MAX_EXACT_BOUND || max < -MAX_EXACT_BOUND || max > MAX_EXACT_BOUND) {
            throw new IllegalArgumentException("bounds must be within +-2^53: min=" + min + ", max=" + max);
        }
        if (min > max) {
            throw new IllegalArgumentException("min > max: min=" + min + ", max=" + max);
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            long v = ((Number) value).longValue();
            return v >= min && v <= max;
        }
        if (value instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) && d == Math.rint(d) && d >= min && d <= max;
        }
        return false;
    }
}
