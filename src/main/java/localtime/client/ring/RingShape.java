package localtime.client.ring;

/**
 * A unit circle in the horizontal plane as {@link #SEGMENTS} line segments, computed once so that drawing the ring
 * allocates nothing per frame. Pure.
 */
public final class RingShape {
    /** Number of segments of the ring. */
    public static final int SEGMENTS = 96;

    private static final float[] COS = new float[SEGMENTS + 1];
    private static final float[] SIN = new float[SEGMENTS + 1];
    private static final float[] TANGENT_X = new float[SEGMENTS];
    private static final float[] TANGENT_Z = new float[SEGMENTS];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = 2.0 * Math.PI * (i % SEGMENTS) / SEGMENTS;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
        for (int i = 0; i < SEGMENTS; i++) {
            float dx = COS[i + 1] - COS[i];
            float dz = SIN[i + 1] - SIN[i];
            float len = (float) Math.sqrt(dx * dx + dz * dz);
            TANGENT_X[i] = dx / len;
            TANGENT_Z[i] = dz / len;
        }
    }

    private RingShape() {
    }

    /** x of point {@code i} (0 to {@link #SEGMENTS}; point {@code SEGMENTS} equals point 0) on the unit circle. */
    public static float x(int i) {
        return COS[i];
    }

    /** z of point {@code i} on the unit circle. */
    public static float z(int i) {
        return SIN[i];
    }

    /** x of the unit direction of segment {@code i} (from point i to point i + 1); used as the line normal. */
    public static float tangentX(int i) {
        return TANGENT_X[i];
    }

    /** z of the unit direction of segment {@code i}. */
    public static float tangentZ(int i) {
        return TANGENT_Z[i];
    }
}
