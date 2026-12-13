package localtime.field;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import localtime.rate.Rates;

/**
 * An immutable snapshot of the active fields of one dimension for one server tick (Local-Time.md, page 3,
 * "Ownership and ordering", item 1).
 *
 * <p>Field references are bucketed by the 16x16x16 chunk sections their sphere intersects. A query looks up the
 * one section that contains the queried position and resolves exact membership only for the fields bucketed there.
 *
 * <p><b>Overlap</b> (page 2): among the fields that cover a position, the one whose centre is nearest wins, comparing
 * squared distances. On an exact tie the field whose owner UUID is lower wins, where "lower" means
 * {@link UUID#compareTo(UUID)} returns a negative value. Note that {@code UUID.compareTo} compares the most and then
 * the least significant 64 bits as <em>signed</em> longs, so this order is not the lexicographic order of the UUID
 * strings. Rates are never multiplied or combined. The rule itself is {@link FieldOverlap#beats}, shared with the
 * direct scan {@link FieldOverlap#nearestCovering}.
 *
 * <p><b>Cost.</b> {@link #resolve}, {@link #rateAt} and their block variants do not allocate. On an empty index they
 * return after one array-length check; otherwise a miss costs one hash probe sequence over a table that is at most
 * half full. Building costs time proportional to the number of sections around each field (at radius 32, at most
 * 7x7x7 candidate sections are tested and at most 5x5x5 are kept per field). Nothing is sized from a configured field limit.
 *
 * <p><b>Coordinates.</b> Section coordinates are {@code floor(v) >> 4}, which floors correctly for negative values.
 * Section keys are packed into 22 bits for x and z and 20 bits for y, which is exact for every position inside the
 * Minecraft world border; positions beyond that may share a bucket with a distant section, which only adds
 * candidates and never changes an answer, because membership is always checked exactly.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM. Immutable and therefore safe to read from
 * any thread.
 */
public final class FieldIndex {
    /** Largest radius, in blocks, an index accepts. Far above any configurable radius (32). */
    public static final double MAX_RADIUS = 1024.0;

    /** The shared empty index: every position resolves to nothing and runs at normal speed. */
    public static final FieldIndex EMPTY = new FieldIndex(List.of(), new long[0], new Field[0][], 0);

    private static final int SECTION_SHIFT = 4;
    private static final double SECTION_SIZE = 16.0;
    /** Beyond this magnitude the sphere-box test is skipped and the whole bounding box is bucketed. */
    private static final double SAFE_COORDINATE = 1.0e9;

    private final List<Field> fields;
    private final long[] keys;
    private final Field[][] buckets;
    private final int shift;

    private FieldIndex(List<Field> fields, long[] keys, Field[][] buckets, int shift) {
        this.fields = fields;
        this.keys = keys;
        this.buckets = buckets;
        this.shift = shift;
    }

    /**
     * Builds an index of the given fields. Returns {@link #EMPTY} for an empty collection.
     *
     * @throws IllegalArgumentException if two fields have the same owner, or a field's radius exceeds
     *                                  {@link #MAX_RADIUS}
     * @throws NullPointerException     if the collection or an element is null
     */
    public static FieldIndex of(Collection<Field> fields) {
        if (fields.isEmpty()) {
            return EMPTY;
        }
        Field[] sorted = fields.toArray(new Field[0]);
        Set<UUID> owners = new HashSet<>();
        for (Field f : sorted) {
            if (!owners.add(f.owner())) {
                throw new IllegalArgumentException("two fields with owner " + f.owner());
            }
            if (f.radius() > MAX_RADIUS) {
                throw new IllegalArgumentException("radius above " + MAX_RADIUS + ": " + f.radius());
            }
        }
        // Deterministic bucket contents regardless of the caller's iteration order.
        Arrays.sort(sorted, Comparator.comparing(Field::owner));

        Map<Long, List<Field>> sections = new HashMap<>();
        for (Field f : sorted) {
            // One extra section on each side: a point just beyond (centre - r), rounded, can still measure exactly r.
            // The sphere-box test below then discards every section the sphere cannot reach.
            double r = f.radius();
            int minX = sectionOf(f.x() - r) - 1;
            int maxX = sectionOf(f.x() + r) + 1;
            int minY = sectionOf(f.y() - r) - 1;
            int maxY = sectionOf(f.y() + r) + 1;
            int minZ = sectionOf(f.z() - r) - 1;
            int maxZ = sectionOf(f.z() + r) + 1;
            for (int sx = minX; sx <= maxX; sx++) {
                for (int sy = minY; sy <= maxY; sy++) {
                    for (int sz = minZ; sz <= maxZ; sz++) {
                        if (sphereTouchesSection(f, sx, sy, sz)) {
                            List<Field> bucket = sections.computeIfAbsent(pack(sx, sy, sz), k -> new ArrayList<>(2));
                            // Two sections may alias to one key far outside the world, so the same field can reach
                            // one bucket twice. Each field is bucketed in one contiguous pass and owners are unique,
                            // so such a repeat can only be the bucket's last element: a constant-time check suffices.
                            if (bucket.isEmpty() || bucket.get(bucket.size() - 1) != f) {
                                bucket.add(f);
                            }
                        }
                    }
                }
            }
        }

        int capacity = Integer.highestOneBit(Math.max(2, sections.size() * 2 - 1)) << 1; // >= 2 * size, power of 2
        int bits = Integer.numberOfTrailingZeros(capacity);
        long[] keys = new long[capacity];
        Field[][] buckets = new Field[capacity][];
        int mask = capacity - 1;
        int shift = 64 - bits;
        for (Map.Entry<Long, List<Field>> e : sections.entrySet()) {
            long key = e.getKey();
            int slot = slot(key, shift);
            while (buckets[slot] != null) {
                slot = (slot + 1) & mask;
            }
            keys[slot] = key;
            buckets[slot] = e.getValue().toArray(new Field[0]);
        }
        return new FieldIndex(List.of(sorted), keys, buckets, shift);
    }

    /** True when the index holds no fields. */
    public boolean isEmpty() {
        return fields.isEmpty();
    }

    /** Number of fields in the index. */
    public int size() {
        return fields.size();
    }

    /** The indexed fields, ordered by owner UUID ({@link UUID#compareTo}). Immutable. */
    public List<Field> fields() {
        return fields;
    }

    /** Number of distinct section buckets. For tests and diagnostics. */
    public int sectionCount() {
        int n = 0;
        for (Field[] b : buckets) {
            if (b != null) {
                n++;
            }
        }
        return n;
    }

    /** Copies of the non-empty section buckets, in table order. For tests only. */
    List<List<Field>> bucketContents() {
        List<List<Field>> out = new ArrayList<>();
        for (Field[] b : buckets) {
            if (b != null) {
                out.add(List.of(b));
            }
        }
        return out;
    }

    /**
     * The field that governs the point, or {@code null} if no field covers it. Use entity feet positions.
     *
     * <p>For a mounted group (a vehicle and its passengers), use the feet position of the root vehicle
     * ({@code Entity.getRootVehicle()}) for every member of the group, so the whole group shares one rate and a
     * mounted owner, whose field is centred on that same root vehicle, is always inside their own field
     * (Local-Time.md, page 2).
     *
     * <p>Does not allocate.
     */
    public Field resolve(double x, double y, double z) {
        if (buckets.length == 0) {
            return null;
        }
        Field[] candidates = bucket(sectionOf(x), sectionOf(y), sectionOf(z));
        if (candidates == null) {
            return null;
        }
        Field best = null;
        double bestDistance = 0.0;
        for (Field f : candidates) {
            double d = f.distanceSquared(x, y, z);
            if (FieldOverlap.beats(f, d, best, bestDistance)) {
                best = f;
                bestDistance = d;
            }
        }
        return best;
    }

    /** The field that governs the centre of block ({@code bx, by, bz}), or {@code null}. Does not allocate. */
    public Field resolveBlock(int bx, int by, int bz) {
        return resolve(bx + 0.5, by + 0.5, bz + 0.5);
    }

    /** The rate in quarter-steps at the point: the winning field's rate, or normal (4) when uncovered. */
    public int rateAt(double x, double y, double z) {
        Field f = resolve(x, y, z);
        return f == null ? Rates.NORMAL : f.rateQuarters();
    }

    /** The rate in quarter-steps at the centre of block ({@code bx, by, bz}); normal (4) when uncovered. */
    public int rateAtBlock(int bx, int by, int bz) {
        return rateAt(bx + 0.5, by + 0.5, bz + 0.5);
    }

    /**
     * The largest {@code value} over the fields whose sphere reaches section ({@code sx, sy, sz}) (the fields bucketed
     * there), or {@code ifNone} when no field does. Does not allocate; on a miss it costs what {@link #resolve} costs.
     */
    public int maxOverSection(int sx, int sy, int sz, ToIntFunction<Field> value, int ifNone) {
        if (buckets.length == 0) {
            return ifNone;
        }
        Field[] candidates = bucket(sx, sy, sz);
        if (candidates == null) {
            return ifNone;
        }
        int max = Integer.MIN_VALUE;
        for (Field f : candidates) {
            max = Math.max(max, value.applyAsInt(f));
        }
        return max;
    }

    @Override
    public String toString() {
        return "FieldIndex[fields=" + fields.size() + ", sections=" + sectionCount() + "]";
    }

    private Field[] bucket(int sx, int sy, int sz) {
        long key = pack(sx, sy, sz);
        int mask = buckets.length - 1;
        int slot = slot(key, shift);
        Field[] b;
        while ((b = buckets[slot]) != null) {
            if (keys[slot] == key) {
                return b;
            }
            slot = (slot + 1) & mask;
        }
        return null;
    }

    /** Section coordinate of a block coordinate: floor division by 16. Saturates for values beyond int range. */
    private static int sectionOf(double v) {
        return ((int) Math.floor(v)) >> SECTION_SHIFT;
    }

    private static long pack(int sx, int sy, int sz) {
        return ((long) (sx & 0x3FFFFF) << 42) | ((long) (sz & 0x3FFFFF) << 20) | (sy & 0xFFFFF);
    }

    private static int slot(long key, int shift) {
        return (int) ((key * 0x9E3779B97F4A7C15L) >>> shift);
    }

    /**
     * Whether the field's sphere reaches the closed box of section (sx, sy, sz). Every point whose section is
     * (sx, sy, sz) lies in that closed box, and floating-point subtraction and squaring are monotonic, so a point
     * the field contains always lies in a section this accepts.
     */
    private static boolean sphereTouchesSection(Field f, int sx, int sy, int sz) {
        if (Math.abs(f.x()) + f.radius() > SAFE_COORDINATE
                || Math.abs(f.y()) + f.radius() > SAFE_COORDINATE
                || Math.abs(f.z()) + f.radius() > SAFE_COORDINATE) {
            return true; // keep the whole bounding box; exact membership still decides
        }
        double dx = axisGap(f.x(), sx);
        double dy = axisGap(f.y(), sy);
        double dz = axisGap(f.z(), sz);
        return dx * dx + dy * dy + dz * dz <= f.radiusSquared();
    }

    private static double axisGap(double centre, int section) {
        double min = section * SECTION_SIZE;
        double max = min + SECTION_SIZE;
        if (centre < min) {
            return min - centre;
        }
        if (centre > max) {
            return centre - max;
        }
        return 0.0;
    }
}
