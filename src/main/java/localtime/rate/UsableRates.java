package localtime.rate;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Builds the server's list of usable rates (DECISIONS.md, D9, D10, D11). Pure: no Minecraft or NeoForge types.
 *
 * <p>A configured preset is usable when it converts exactly to quarter-steps and {@link Rates#isAllowed} accepts it
 * under the given maximum and experimental flag (so: not 1x, at most {@code maxRateQuarters}, at most 8x unless
 * experimental, at most 512x). The list is deduplicated after conversion to quarters ({@code 2} and {@code 2.0} are
 * the same rate), keeps first-seen order, and may be empty.
 */
public final class UsableRates {
    private UsableRates() {
    }

    /**
     * @param presets           the configured presets; elements that are not {@link Number}s, are not exact
     *                          positive multiples of 0.25, or are not allowed are dropped
     * @param maxRateQuarters   the configured maximum rate in quarter-steps
     * @param experimentalRates whether rates above 8x may be used
     * @return an immutable list of usable rates in quarter-steps, in first-seen order, without duplicates
     */
    public static List<Integer> compute(List<?> presets, int maxRateQuarters, boolean experimentalRates) {
        Set<Integer> usable = new LinkedHashSet<>();
        for (Object value : presets) {
            if (!(value instanceof Number n)) {
                continue;
            }
            OptionalInt q = Rates.toQuarters(n.doubleValue());
            if (q.isPresent() && Rates.isAllowed(q.getAsInt(), maxRateQuarters, experimentalRates)) {
                usable.add(q.getAsInt());
            }
        }
        return List.copyOf(usable); // keeps the set's insertion order
    }

    /** True when {@code quarters} is in {@code usable}. Does not allocate. */
    public static boolean contains(List<Integer> usable, int quarters) {
        for (int i = 0, n = usable.size(); i < n; i++) {
            if (usable.get(i) == quarters) {
                return true;
            }
        }
        return false;
    }
}
