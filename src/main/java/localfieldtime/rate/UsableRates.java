package localfieldtime.rate;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Builds the server's list of usable rates, with no Minecraft types: the configured presets that convert exactly to
 * quarter-steps and that {@link Rates#isAllowed} accepts, deduplicated after conversion ({@code 2} and {@code 2.0} are
 * one rate), in first-seen order, possibly empty.
 */
public final class UsableRates {
    private UsableRates() {
    }

    /** The usable rates in quarter-steps, immutable; elements that are not usable {@link Number}s are dropped. */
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

    /**
     * The largest rate in {@code usable} below {@code currentQuarters} that is still fast (above normal speed), or
     * empty: the preset overload protection slows a field to. {@code currentQuarters} need not be in the list.
     */
    public static OptionalInt nextLowerFast(List<Integer> usable, int currentQuarters) {
        int best = 0;
        for (int i = 0, n = usable.size(); i < n; i++) {
            int q = usable.get(i);
            if (q > Rates.NORMAL && q < currentQuarters && q > best) {
                best = q;
            }
        }
        return best == 0 ? OptionalInt.empty() : OptionalInt.of(best);
    }
}
