package localtime.config;

/**
 * Pure validation predicates for config values. No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class ConfigChecks {
    /** Largest bound magnitude, 2^53, up to which every {@code long} converts to {@code double} exactly. */
    public static final long MAX_EXACT_BOUND = 1L << 53;

    private ConfigChecks() {
    }

    /**
     * True when {@code value} is a {@link Number} holding a whole number from {@code min} to {@code max} inclusive.
     *
     * <p>TOML integers ({@code 8}) are accepted. TOML floats are accepted only when they are whole ({@code 8.0});
     * a fractional value such as {@code 8.9} is rejected rather than truncated. NaN and infinities are rejected.
     *
     * <p>Floating-point values are compared against the bounds as {@code double}, which is exact only while the
     * bounds are at most 2^53 ({@link #MAX_EXACT_BOUND}) in magnitude, so larger bounds are refused.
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
