package localfieldtime.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import localfieldtime.AllocationProbe;
import org.junit.jupiter.api.Test;

class FieldIndexTest {
    private static final int NORMAL = 4;
    private static final UUID LOW = new UUID(0L, 1L);
    private static final UUID HIGH = new UUID(0L, 2L);

    private static Field field(UUID owner, double x, double y, double z, double r, int rate) {
        return new Field(owner, x, y, z, r, rate);
    }

    /** Reference implementation: linear scan with the same overlap rule. */
    private static Field bruteForce(List<Field> fields, double x, double y, double z) {
        Field best = null;
        double bestD = 0;
        for (Field f : fields) {
            double d = f.distanceSquared(x, y, z);
            if (d <= f.radiusSquared()
                    && (best == null || d < bestD || (d == bestD && f.owner().compareTo(best.owner()) < 0))) {
                best = f;
                bestD = d;
            }
        }
        return best;
    }

    @Test
    void emptyIndexIsSharedAndNormal() {
        assertSame(FieldIndex.EMPTY, FieldIndex.of(List.of()));
        assertTrue(FieldIndex.EMPTY.isEmpty());
        assertEquals(0, FieldIndex.EMPTY.size());
        assertNull(FieldIndex.EMPTY.resolve(0, 0, 0));
        assertEquals(NORMAL, FieldIndex.EMPTY.rateAt(0, 0, 0));
        assertEquals(NORMAL, FieldIndex.EMPTY.rateAtBlock(-5, -64, 7));
    }

    @Test
    void insideResolvesToTheFieldAndOutsideToNormal() {
        Field f = field(LOW, 0.5, 64.0, 0.5, 8, 16);
        FieldIndex index = FieldIndex.of(List.of(f));
        assertTrue(!index.isEmpty() && index.size() == 1);
        assertSame(f, index.resolve(0.5, 64.0, 0.5));
        assertEquals(16, index.rateAt(8.5, 64.0, 0.5));             // exactly on the edge
        assertEquals(NORMAL, index.rateAt(Math.nextUp(8.5), 64.0, 0.5));
        assertEquals(16, index.rateAt(0.5, 72.0, 0.5));              // vertical edge
        assertEquals(NORMAL, index.rateAt(0.5, Math.nextUp(72.0), 0.5));
        assertEquals(NORMAL, index.rateAt(6.5, 70.0, 0.5));          // vertical distance counts
        assertEquals(NORMAL, index.rateAt(1000, 64, 1000));          // no bucket at all
        assertEquals(NORMAL, index.rateAt(14.0, 64.0, 0.5));         // bucket exists, membership fails
    }

    @Test
    void equalDistanceOverlapGoesToTheLowerUuidInBothInsertionOrders() {
        Field low = field(LOW, -4, 64, 0, 8, 1);
        Field high = field(HIGH, 4, 64, 0, 8, 32);
        for (List<Field> order : List.of(List.of(low, high), List.of(high, low))) {
            FieldIndex index = FieldIndex.of(order);
            assertSame(low, index.resolve(0, 64, 0));
            assertEquals(1, index.rateAt(0, 64, 0));
            assertEquals(1, index.rateAt(0, 70, 0)); // still equidistant, still covered by both
        }
    }

    @Test
    void tieBreakUsesUuidCompareToWhichIsSigned() {
        // compareTo treats the most significant bits as a signed long, so ffffffff-... is LOWER than 00000000-...
        UUID negative = new UUID(-1L, 0L);
        UUID positive = new UUID(1L, 0L);
        assertTrue(negative.compareTo(positive) < 0);
        assertTrue(negative.toString().compareTo(positive.toString()) > 0);
        Field a = field(negative, -4, 0, 0, 8, 2);
        Field b = field(positive, 4, 0, 0, 8, 8);
        assertSame(a, FieldIndex.of(List.of(b, a)).resolve(0, 0, 0));
        assertSame(a, FieldIndex.of(List.of(a, b)).resolve(0, 0, 0));
    }

    @Test
    void nearestCentreWinsRegardlessOfRate() {
        Field slow = field(HIGH, 0, 64, 0, 8, 1);
        Field fast = field(LOW, 5, 64, 0, 8, 32);
        FieldIndex index = FieldIndex.of(List.of(slow, fast));
        assertEquals(1, index.rateAt(1, 64, 0));  // 1 vs 16
        assertEquals(1, index.rateAt(2.4, 64, 0));
        assertEquals(32, index.rateAt(2.6, 64, 0));
        assertEquals(32, index.rateAt(4, 64, 0));
        // A much larger field does not win at a point nearer another field's centre.
        Field big = field(LOW, 0, 0, 0, 30, 32);
        Field small = field(HIGH, 20, 0, 0, 3, 1);
        FieldIndex index2 = FieldIndex.of(List.of(big, small));
        assertEquals(1, index2.rateAt(19, 0, 0));
        assertEquals(32, index2.rateAt(9, 0, 0));
        assertEquals(32, index2.rateAt(23.5, 0, 0)); // outside small, inside big
    }

    @Test
    void ratesAreNeverCombined() {
        Field a = field(LOW, 0, 0, 0, 8, 16);
        Field b = field(HIGH, 1, 0, 0, 8, 16);
        FieldIndex index = FieldIndex.of(List.of(a, b));
        assertEquals(16, index.rateAt(0.5, 0, 0)); // equidistant: one field's rate, not 16 * 16
    }

    @Test
    void negativeCoordinatesBucketWithFloorDivision() {
        Field f = field(LOW, -16.0, -40.0, -16.0, 1.0, 2);
        FieldIndex index = FieldIndex.of(List.of(f));
        // x = -16.5 is in section -2; x = -15.5 is in section -1. Both inside.
        assertEquals(2, index.rateAt(-16.5, -40.0, -16.0));
        assertEquals(2, index.rateAt(-15.5, -40.0, -16.0));
        assertEquals(2, index.rateAt(-16.0, -41.0, -16.0));
        assertEquals(2, index.rateAt(-16.0, -39.5, -15.5));
        assertEquals(2, index.rateAt(-17.0, -40.0, -16.0));
        assertEquals(NORMAL, index.rateAt(Math.nextDown(-17.0), -40.0, -16.0));
        assertEquals(NORMAL, index.rateAt(-15.5, -40.0, -14.5));
        // Truncating division would put -0.5 in section 0; flooring puts it in -1.
        Field nearZero = field(LOW, -0.5, -0.5, -0.5, 0.5, 8);
        FieldIndex index2 = FieldIndex.of(List.of(nearZero));
        assertEquals(8, index2.rateAt(-0.75, -0.5, -0.5));
        assertEquals(8, index2.rateAt(-0.25, -0.25, -0.25));
        assertEquals(8, index2.rateAt(0.0, -0.5, -0.5)); // edge, section 0
        assertEquals(8, index2.rateAtBlock(-1, -1, -1));
        assertEquals(NORMAL, index2.rateAtBlock(0, -1, -1));
    }

    @Test
    void farNegativeCoordinates() {
        Field f = field(LOW, -29_999_000.5, -60.0, -29_999_000.5, 8, 32);
        FieldIndex index = FieldIndex.of(List.of(f));
        assertEquals(32, index.rateAt(-29_999_008.5, -60.0, -29_999_000.5));
        assertEquals(NORMAL, index.rateAt(Math.nextDown(-29_999_008.5), -60.0, -29_999_000.5));
        assertEquals(32, index.rateAtBlock(-29_999_001, -61, -29_999_001));
        assertEquals(NORMAL, index.rateAt(29_999_000.5, -60.0, 29_999_000.5));
    }

    @Test
    void fieldStraddlingSectionCornersIsFoundInEverySection() {
        // Centre on the corner shared by eight sections.
        Field f = field(LOW, 16.0, 16.0, 16.0, 8, 16);
        FieldIndex index = FieldIndex.of(List.of(f));
        assertEquals(8, index.sectionCount());
        for (int dx = -1; dx <= 1; dx += 2) {
            for (int dy = -1; dy <= 1; dy += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    assertEquals(16, index.rateAt(16 + 4 * dx, 16 + 4 * dy, 16 + 4 * dz));
                    assertEquals(NORMAL, index.rateAt(16 + 5 * dx, 16 + 5 * dy, 16 + 5 * dz));
                }
            }
        }
    }

    @Test
    void onlySectionsTheSphereReachesAreBucketed() {
        // Centre of section (0,0,0), radius 8: reaches the six face neighbours (at distance exactly 8),
        // not the edge or corner neighbours (sqrt(128) and sqrt(192)).
        Field f = field(LOW, 8, 8, 8, 8, 16);
        FieldIndex index = FieldIndex.of(List.of(f));
        assertEquals(7, index.sectionCount());
        assertEquals(16, index.rateAt(0, 8, 8));
        assertEquals(16, index.rateAt(16, 8, 8));
        assertEquals(16, index.rateAt(8, 8, 16));
        assertEquals(NORMAL, index.rateAt(-0.5, 8, 8));
        assertEquals(NORMAL, index.rateAt(0, 9, 9));
    }

    @Test
    void indexAgreesWithFieldContainsJustAcrossASectionBoundary() {
        // x = -4.9e-324 lies in section -1, but 8 - x rounds to exactly 8.0, so Field.contains says inside.
        // The index must give the same answer as the exact test, so section -1 has to be a candidate.
        Field f = field(LOW, 8, 8, 8, 8, 16);
        double x = Math.nextDown(0.0);
        assertTrue(f.contains(x, 8, 8));
        assertEquals(16, FieldIndex.of(List.of(f)).rateAt(x, 8, 8));
    }

    @Test
    void movedCentreGivesANewAnswerAfterRebuild() {
        Field before = field(LOW, 0, 64, 0, 8, 16);
        FieldIndex first = FieldIndex.of(List.of(before));
        assertEquals(16, first.rateAt(0, 64, 0));
        assertEquals(NORMAL, first.rateAt(30, 64, 0));

        Field after = field(LOW, 30, 64, 0, 8, 16);
        FieldIndex second = FieldIndex.of(List.of(after));
        assertEquals(NORMAL, second.rateAt(0, 64, 0));
        assertEquals(16, second.rateAt(30, 64, 0));
        // The earlier snapshot is immutable and keeps its answer for the rest of its tick.
        assertEquals(16, first.rateAt(0, 64, 0));
    }

    @Test
    void indexDoesNotDependOnTheCallersCollection() {
        List<Field> input = new ArrayList<>(List.of(field(LOW, 0, 0, 0, 8, 16)));
        FieldIndex index = FieldIndex.of(input);
        input.clear();
        assertEquals(16, index.rateAt(0, 0, 0));
        assertThrows(UnsupportedOperationException.class, () -> index.fields().clear());
    }

    @Test
    void rejectsDuplicateOwnersAndHugeRadius() {
        assertThrows(IllegalArgumentException.class,
                () -> FieldIndex.of(List.of(field(LOW, 0, 0, 0, 8, 16), field(LOW, 50, 0, 0, 8, 2))));
        assertThrows(IllegalArgumentException.class, () -> FieldIndex.of(List.of(field(LOW, 0, 0, 0, 2000, 16))));
    }

    @Test
    void manyFieldsWithTheSameCentreAreBucketedOnceEach() {
        Random random = new Random(64);
        List<Field> fields = new ArrayList<>();
        Set<UUID> owners = new HashSet<>();
        while (fields.size() < 64) {
            UUID owner = new UUID(random.nextLong(), random.nextLong());
            if (owners.add(owner)) {
                fields.add(field(owner, 100.5, 64.0, -200.5, 8, 1 + random.nextInt(64)));
            }
        }
        Field lowest = fields.get(0);
        for (Field f : fields) {
            if (f.owner().compareTo(lowest.owner()) < 0) {
                lowest = f;
            }
        }
        FieldIndex index = FieldIndex.of(fields);
        assertEquals(64, index.size());
        List<List<Field>> buckets = index.bucketContents();
        assertTrue(!buckets.isEmpty());
        for (List<Field> bucket : buckets) {
            Set<Field> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Field f : bucket) {
                assertTrue(seen.add(f), "field " + f.owner() + " appears twice in one bucket");
            }
            assertEquals(64, bucket.size(), "every field reaches every section of the shared sphere");
        }
        assertSame(lowest, index.resolve(100.5, 64.0, -200.5));
        assertNull(index.resolve(100.5 + 8.5, 64.0, -200.5));
        assertNull(index.resolve(1000, 64, 1000));
    }

    @Test
    void matchesBruteForceOnRandomFields() {
        Random random = new Random(12345);
        for (int trial = 0; trial < 200; trial++) {
            List<Field> fields = new ArrayList<>();
            int n = 1 + random.nextInt(8);
            double baseX = (random.nextInt(2001) - 1000) * 16.0;
            double baseZ = (random.nextInt(2001) - 1000) * 16.0;
            for (int i = 0; i < n; i++) {
                // Quarter-block grid so that exact ties and exact edges occur often.
                double x = baseX + (random.nextInt(161) - 80) / 4.0;
                double y = (random.nextInt(161) - 80) / 4.0;
                double z = baseZ + (random.nextInt(161) - 80) / 4.0;
                fields.add(field(new UUID(random.nextLong(), random.nextLong()), x, y, z,
                        1 + random.nextInt(32), 1 + random.nextInt(64)));
            }
            Collections.shuffle(fields, random);
            FieldIndex index = FieldIndex.of(fields);
            for (int q = 0; q < 500; q++) {
                double x = baseX + (random.nextInt(321) - 160) / 4.0;
                double y = (random.nextInt(321) - 160) / 4.0;
                double z = baseZ + (random.nextInt(321) - 160) / 4.0;
                assertSame(bruteForce(fields, x, y, z), index.resolve(x, y, z),
                        "trial " + trial + " at " + x + ", " + y + ", " + z);
            }
        }
    }

    @Test
    void maxOverSectionSeesExactlyTheFieldsBucketedThere() {
        Field fast = field(LOW, 8.0, 72.0, 8.0, 8, 16);   // centre of section (0, 4, 0)
        Field slow = field(HIGH, 30.0, 72.0, 8.0, 8, 1);  // centre in section (1, 4, 0)
        FieldIndex index = FieldIndex.of(List.of(fast, slow));
        assertEquals(-1, FieldIndex.EMPTY.maxOverSection(0, 4, 0, Field::rateQuarters, -1));
        assertEquals(16, index.maxOverSection(0, 4, 0, Field::rateQuarters, -1));
        assertEquals(16, index.maxOverSection(1, 4, 0, Field::rateQuarters, -1), "both reach (1,4,0)");
        assertEquals(1, index.maxOverSection(2, 4, 0, Field::rateQuarters, -1), "only the slow one");
        assertEquals(-1, index.maxOverSection(5, 4, 5, Field::rateQuarters, -1));
        assertEquals(-1, index.maxOverSection(0, 6, 0, Field::rateQuarters, -1));
        // Agrees with "some field covers a block of the section" on a scan of the neighbourhood.
        for (int sx = -2; sx <= 3; sx++) {
            for (int sy = 2; sy <= 6; sy++) {
                for (int sz = -2; sz <= 2; sz++) {
                    boolean covered = false;
                    for (int x = 0; x < 16 && !covered; x++) {
                        for (int y = 0; y < 16 && !covered; y++) {
                            for (int z = 0; z < 16 && !covered; z++) {
                                covered = index.resolveBlock(sx * 16 + x, sy * 16 + y, sz * 16 + z) != null;
                            }
                        }
                    }
                    if (covered) {
                        assertTrue(index.maxOverSection(sx, sy, sz, f -> 1, 0) == 1,
                                "a section with a covered block is touched: " + sx + "," + sy + "," + sz);
                    }
                }
            }
        }
    }

    @Test
    void maxOverSectionDoesNotAllocate() {
        FieldIndex index = FieldIndex.of(List.of(field(LOW, 0, 64, 0, 8, 16), field(HIGH, 6, 64, 0, 8, 1)));
        java.util.function.ToIntFunction<Field> rate = Field::rateQuarters;
        long[] sink = new long[2];
        AllocationProbe.assertAllocatesLessThan(64 * 1024, 100_000, 1_000_000, () -> {
            long i = sink[1]++;
            int sx = (int) (i % 20) - 10;
            int sz = (int) ((i / 20) % 20) - 10;
            sink[0] += index.maxOverSection(sx, 4, sz, rate, 0);   // hits and misses
            sink[0] += FieldIndex.EMPTY.maxOverSection(sx, 4, sz, rate, 0);
        });
        assertTrue(sink[0] > 0);
    }

    @Test
    void queriesDoNotAllocate() {
        List<Field> fields = List.of(
                field(LOW, 0, 64, 0, 8, 16),
                field(HIGH, 6, 64, 0, 8, 1),
                field(new UUID(5, 5), -40, 64, -40, 32, 32));
        FieldIndex index = FieldIndex.of(fields);
        long[] sink = new long[2];
        AllocationProbe.assertAllocatesLessThan(64 * 1024, 100_000, 1_000_000, () -> {
            long i = sink[1]++;
            double x = (i % 200) - 100.25;
            double z = ((i / 200) % 200) - 100.25;
            sink[0] += index.rateAt(x, 64.0, z);                   // hits and misses
            sink[0] += index.rateAtBlock((int) x, 64, (int) z);
            Field f = index.resolve(x, 64.5, z);
            sink[0] += f == null ? 0 : 1;
            sink[0] += FieldIndex.EMPTY.rateAt(x, 64.0, z);
        });
        assertTrue(sink[0] > 0);
    }
}
