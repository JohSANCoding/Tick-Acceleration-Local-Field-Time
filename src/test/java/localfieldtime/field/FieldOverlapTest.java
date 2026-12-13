package localfieldtime.field;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The direct scan {@link FieldOverlap#nearestCovering} gives exactly the answer of {@link FieldIndex#resolve}. */
class FieldOverlapTest {
    private static final UUID LOW = new UUID(0, 5);
    private static final UUID HIGH = new UUID(0, 9);
    /** Lower than {@link #POSITIVE} under the signed {@code UUID.compareTo}, though its string sorts after it. */
    private static final UUID NEGATIVE = new UUID(-1L, 0L);
    private static final UUID POSITIVE = new UUID(1L, 0L);

    private static Field field(UUID owner, double x, double y, double z, double radius) {
        return new Field(owner, x, y, z, radius, 16);
    }

    /** Asserts both answers are the same field object (or both null) and returns it. */
    private static Field assertParity(List<Field> fields, double x, double y, double z) {
        return assertParity(FieldIndex.of(fields), fields, x, y, z);
    }

    private static Field assertParity(FieldIndex index, List<Field> fields, double x, double y, double z) {
        Field indexed = index.resolve(x, y, z);
        Field scanned = FieldOverlap.nearestCovering(fields, x, y, z);
        if (indexed != scanned) {
            assertSame(indexed, scanned, "at (" + x + ", " + y + ", " + z + ") with " + fields);
        }
        return scanned;
    }

    /**
     * For each field and each of its six axis faces: the point exactly on the radius and its two neighbours in world
     * coordinates along that same axis. The world edge is computed first and then stepped by one ulp, because stepping
     * the offset before adding the centre can round straight back onto the boundary (64 + nextUp(8.0) is 72).
     */
    private static void assertParityOnBoundaries(List<Field> fields) {
        FieldIndex index = FieldIndex.of(fields);
        for (Field f : fields) {
            double[] centre = {f.x(), f.y(), f.z()};
            for (int axis = 0; axis < 3; axis++) {
                for (double sign : new double[] {-1.0, 1.0}) {
                    double edge = centre[axis] + sign * f.radius();
                    for (double world : new double[] {edge, Math.nextDown(edge), Math.nextUp(edge)}) {
                        double[] p = centre.clone();
                        p[axis] = world;
                        assertParity(index, fields, p[0], p[1], p[2]);
                    }
                }
            }
        }
    }

    @Test
    void noFields() {
        assertNull(FieldOverlap.nearestCovering(List.of(), 0, 0, 0));
        assertNull(assertParity(List.of(), 0, 0, 0));
    }

    @Test
    void oneFieldBoundaries() {
        Field f = field(LOW, 0.5, 64.0, 0.5, 8);
        List<Field> fields = List.of(f);
        assertSame(f, assertParity(fields, 8.5, 64.0, 0.5), "exactly on the radius is inside");
        assertSame(f, assertParity(fields, 8.4, 64.0, 0.5), "just inside");
        assertNull(assertParity(fields, 8.6, 64.0, 0.5), "just outside");
        assertNull(assertParity(fields, 0.5, 72.0001, 0.5), "just outside vertically");
        assertParityOnBoundaries(fields);
    }

    @Test
    void equalDistanceTieGoesToTheLowerUuid() {
        Field low = field(LOW, 0, 64, 0, 8);
        Field high = field(HIGH, 6, 64, 0, 8);
        assertSame(low, assertParity(List.of(low, high), 3, 64, 0));
        assertSame(low, assertParity(List.of(high, low), 3, 64, 0), "independent of list order");
    }

    @Test
    void tieBreakIsTheSignedUuidOrder() {
        Field negative = field(NEGATIVE, 0, 64, 0, 8);
        Field positive = field(POSITIVE, 6, 64, 0, 8);
        assertSame(negative, assertParity(List.of(positive, negative), 3, 64, 0));
        assertSame(negative, assertParity(List.of(negative, positive), 3, 64, 0));
    }

    @Test
    void severalOverlappingFieldsAgreeEverywhere() {
        List<Field> fields = new ArrayList<>(List.of(
                field(LOW, 0.0, 64.0, 0.0, 8),
                field(HIGH, 6.0, 64.0, 0.0, 8),
                field(NEGATIVE, 16.0, 70.0, -16.0, 32),
                field(POSITIVE, -15.75, 63.5, 15.25, 1),
                field(new UUID(7, 7), -40.0, 64.0, -40.0, 20)));
        assertParityOnBoundaries(fields);
        FieldIndex index = FieldIndex.of(fields);
        for (double x = -64; x <= 64; x += 1.5) {
            for (double y = 30; y <= 100; y += 3.5) {
                for (double z = -64; z <= 64; z += 1.5) {
                    assertParity(index, fields, x, y, z);
                }
            }
        }
        // Points equidistant from two centres on the bisector of LOW and HIGH: decided by UUID.
        for (double z = -8; z <= 8; z += 0.25) {
            assertParity(index, fields, 3.0, 64.0, z);
        }
    }
}
