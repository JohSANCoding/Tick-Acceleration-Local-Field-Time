package localfieldtime.client.ring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RingShapeTest {
    @Test
    void pointsLieOnTheUnitCircleAndClose() {
        for (int i = 0; i <= RingShape.SEGMENTS; i++) {
            float x = RingShape.x(i);
            float z = RingShape.z(i);
            assertEquals(1.0, x * x + z * z, 1e-5);
        }
        assertEquals(RingShape.x(0), RingShape.x(RingShape.SEGMENTS));
        assertEquals(RingShape.z(0), RingShape.z(RingShape.SEGMENTS));
    }

    @Test
    void tangentsAreUnitAndAlongSegments() {
        for (int i = 0; i < RingShape.SEGMENTS; i++) {
            float tx = RingShape.tangentX(i);
            float tz = RingShape.tangentZ(i);
            assertEquals(1.0, tx * tx + tz * tz, 1e-5);
            float dx = RingShape.x(i + 1) - RingShape.x(i);
            float dz = RingShape.z(i + 1) - RingShape.z(i);
            assertEquals(0.0, tx * dz - tz * dx, 1e-6); // parallel
        }
    }
}
