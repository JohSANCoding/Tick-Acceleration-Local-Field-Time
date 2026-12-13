package localfieldtime.field;

import java.util.List;
import java.util.UUID;

/**
 * The overlap rule in one place, so an index lookup ({@link FieldIndex#resolve}) and a direct scan cannot disagree:
 * among the covering fields the nearest centre wins; on an exact tie, the lower owner by {@link UUID#compareTo(UUID)},
 * which compares signed 64-bit halves and so is not the order of the UUID strings.
 */
public final class FieldOverlap {
    private FieldOverlap() {
    }

    /**
     * Whether {@code candidate}, at squared distance {@code distanceSquared} from the point, covers the point and
     * beats {@code best} (the winner so far, or {@code null}) at squared distance {@code bestDistanceSquared}.
     * Does not allocate.
     */
    public static boolean beats(Field candidate, double distanceSquared, Field best, double bestDistanceSquared) {
        return distanceSquared <= candidate.radiusSquared()
                && (best == null || distanceSquared < bestDistanceSquared
                    || (distanceSquared == bestDistanceSquared && candidate.owner().compareTo(best.owner()) < 0));
    }

    /**
     * The field of {@code fields} that governs the point, or {@code null}: the same answer as
     * {@code FieldIndex.of(fields).resolve(x, y, z)}, without building an index. Linear in the number of fields; use
     * it for one query, and a {@link FieldIndex} for many queries against the same fields. Does not allocate.
     */
    public static Field nearestCovering(List<Field> fields, double x, double y, double z) {
        Field best = null;
        double bestDistance = 0.0;
        for (int i = 0, n = fields.size(); i < n; i++) {
            Field f = fields.get(i);
            double d = f.distanceSquared(x, y, z);
            if (beats(f, d, best, bestDistance)) {
                best = f;
                bestDistance = d;
            }
        }
        return best;
    }
}
