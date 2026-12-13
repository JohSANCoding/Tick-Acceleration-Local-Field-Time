package localfieldtime.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class FieldTest {
    private static final UUID OWNER = new UUID(0L, 1L);

    @Test
    void exactRadiusIsInsideAndNextRepresentableDistanceIsNot() {
        Field f = new Field(OWNER, 0.0, 64.0, 0.0, 8.0, 16);
        assertTrue(f.contains(8.0, 64.0, 0.0));
        assertFalse(f.contains(Math.nextUp(8.0), 64.0, 0.0));
        assertTrue(f.contains(-8.0, 64.0, 0.0));
        assertFalse(f.contains(Math.nextDown(-8.0), 64.0, 0.0));
        assertTrue(f.contains(0.0, 64.0, 8.0));
        assertFalse(f.contains(0.0, 64.0, Math.nextUp(8.0)));
    }

    @Test
    void exactRadiusWithAnOffsetCentre() {
        Field f = new Field(OWNER, 100.0, 64.0, -300.0, 8.0, 16);
        assertTrue(f.contains(108.0, 64.0, -300.0));
        assertFalse(f.contains(Math.nextUp(108.0), 64.0, -300.0));
        assertTrue(f.contains(100.0, 64.0, -308.0));
        assertFalse(f.contains(100.0, 64.0, Math.nextDown(-308.0)));
    }

    @Test
    void verticalDistanceCounts() {
        Field f = new Field(OWNER, 0.0, 64.0, 0.0, 8.0, 16);
        assertTrue(f.contains(0.0, 72.0, 0.0));
        assertFalse(f.contains(0.0, Math.nextUp(72.0), 0.0));
        assertTrue(f.contains(0.0, 56.0, 0.0));
        assertFalse(f.contains(0.0, Math.nextDown(56.0), 0.0));
        // Horizontally 6 blocks away (inside a cylinder of radius 8) but 6 blocks up: distance sqrt(72) > 8.
        assertFalse(f.contains(6.0, 70.0, 0.0));
        assertTrue(f.contains(6.0, 64.0, 0.0));
    }

    @Test
    void sphereIsNotACube() {
        Field f = new Field(OWNER, 0.0, 0.0, 0.0, 8.0, 16);
        assertFalse(f.contains(5.0, 5.0, 5.0)); // 75 > 64, though each axis is within 8
        assertTrue(f.contains(4.0, 4.0, 4.0));  // 48
    }

    @Test
    void blocksAreTestedAtTheirCentre() {
        // Centre on the middle of block (0, 64, 0).
        Field f = new Field(OWNER, 0.5, 64.5, 0.5, 8.0, 16);
        assertTrue(f.containsBlock(8, 64, 0));    // centre 8.5: distance exactly 8
        assertFalse(f.containsBlock(9, 64, 0));
        assertTrue(f.containsBlock(-8, 64, 0));   // centre -7.5: distance exactly 8
        assertFalse(f.containsBlock(-9, 64, 0));
        assertTrue(f.containsBlock(0, 72, 0));
        assertFalse(f.containsBlock(0, 73, 0));
        assertTrue(f.containsBlock(0, 56, 0));
        assertFalse(f.containsBlock(0, 55, 0));
    }

    @Test
    void nanIsNeverInside() {
        Field f = new Field(OWNER, 0.0, 0.0, 0.0, 8.0, 16);
        assertFalse(f.contains(Double.NaN, 0.0, 0.0));
    }

    @Test
    void rejectsInvalidArguments() {
        assertThrows(NullPointerException.class, () -> new Field(null, 0, 0, 0, 8, 16));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, Double.NaN, 0, 0, 8, 16));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, 0, Double.POSITIVE_INFINITY, 0, 8, 16));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, 0, 0, 0, 0.0, 16));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, 0, 0, 0, -1.0, 16));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, 0, 0, 0, Double.NaN, 16));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, 0, 0, 0, 8, 0));
        assertThrows(IllegalArgumentException.class, () -> new Field(OWNER, 0, 0, 0, 8, -4));
    }

    @Test
    void valueEquality() {
        Field a = new Field(OWNER, 1, 2, 3, 8, 16);
        assertEquals(a, new Field(OWNER, 1, 2, 3, 8, 16));
        assertEquals(a.hashCode(), new Field(OWNER, 1, 2, 3, 8, 16).hashCode());
        assertNotEquals(a, new Field(OWNER, 1, 2, 3, 8, 1));
        assertNotEquals(a, new Field(OWNER, 1, 2, 4, 8, 16));
        assertNotEquals(a, new Field(new UUID(0L, 2L), 1, 2, 3, 8, 16));
        assertEquals(64.0, a.radiusSquared());
    }
}
