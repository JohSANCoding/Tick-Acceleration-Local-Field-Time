package localtime.config;

/**
 * Pure validation predicates for config values. No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class ConfigChecks {
    private ConfigChecks() {
    }

    /**
     * True when {@code value} is a {@link Number} holding a whole number from {@code min} to {@code max} inclusive.
     *
     * <p>TOML integers ({@code 8}) are accepted. TOML floats are accepted only when they are whole ({@code 8.0});
     * a fractional value such as {@code 8.9} is rejected rather than truncated. NaN and infinities are rejected.
     */
    public static boolean isWholeInRange(Object value, long min, long max) {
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
