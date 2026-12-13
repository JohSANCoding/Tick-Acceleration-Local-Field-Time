package localtime.net;

import localtime.config.ServerConfig;
import localtime.field.FieldIndex;
import localtime.rate.Rates;

/**
 * Constants of LocalTime's network protocol (Local-Time.md, page 5, "Dependencies and protocol"). Pure: no Minecraft
 * or NeoForge types.
 *
 * <p>All four payloads are registered with {@link #VERSION} and are required (not optional): the mod must be
 * installed on both sides, and NeoForge refuses a connection whose payload versions differ. Change the version
 * whenever the wire format or the meaning of a field changes.
 *
 * <p>The bounds below are what a receiver accepts. The rate bound describes what the receiver can process, not the
 * server's policy, which is narrower and enforced by the server. The radius bound is the server's own supported range
 * ({@link ServerConfig#MAX_RADIUS}), so a broken or hostile server cannot make a client build a large section index
 * from one field.
 */
public final class Protocol {
    /** Version string of every LocalTime payload. */
    public static final String VERSION = "1";

    /** Highest rate in quarter-steps on the wire: 512x, the hard limit of {@link Rates}. */
    public static final int MAX_RATE_QUARTERS = Rates.HARD_LIMIT;

    /**
     * Largest radius in blocks on the wire: the largest radius the server can be configured with,
     * {@link ServerConfig#MAX_RADIUS} (one shared constant). A compile-time constant, so reading it does not load
     * {@code ServerConfig}. Well within what a {@link FieldIndex} accepts ({@link FieldIndex#MAX_RADIUS}).
     */
    public static final int MAX_RADIUS = ServerConfig.MAX_RADIUS;

    /** Longest dimension id, in characters, a receiver accepts (vanilla's default string limit). */
    public static final int MAX_DIMENSION_ID_LENGTH = 32767;

    private Protocol() {
    }

    /** True when {@code quarters} may describe an active field: 1 to 2048 and not normal speed (4). */
    public static boolean isFieldRate(int quarters) {
        return Rates.isAllowed(quarters, MAX_RATE_QUARTERS, true);
    }

    /** True when {@code radius} is a radius a receiver accepts: 1 to {@link #MAX_RADIUS}. */
    public static boolean isRadius(int radius) {
        return radius >= 1 && radius <= MAX_RADIUS;
    }

    /**
     * True when {@code id} has the form of a Minecraft resource location, {@code namespace:path}, with the characters
     * vanilla allows ({@code [a-z0-9_.-]} in the namespace, the same plus {@code /} in the path), both parts
     * non-empty, and at most {@link #MAX_DIMENSION_ID_LENGTH} characters.
     */
    public static boolean isDimensionId(String id) {
        if (id == null || id.isEmpty() || id.length() > MAX_DIMENSION_ID_LENGTH) {
            return false;
        }
        int colon = id.indexOf(':');
        if (colon <= 0 || colon == id.length() - 1) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (i == colon) {
                continue;
            }
            boolean common = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-';
            if (!common && !(i > colon && c == '/')) {
                return false;
            }
        }
        return true;
    }
}
