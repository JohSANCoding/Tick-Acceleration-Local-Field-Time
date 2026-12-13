package localtime.field;

import java.util.Objects;
import java.util.UUID;

/**
 * One active field as seen in one server tick: an immutable value.
 *
 * <p>Membership is a sphere with a sharp, inclusive edge (Local-Time.md, page 2, "What counts as inside"): a point is
 * inside when its squared 3D distance from the centre is at most the squared radius. Blocks are tested at their
 * centre ({@code x + 0.5, y + 0.5, z + 0.5}); entities at their feet position.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class Field {
    private final UUID owner;
    private final double x;
    private final double y;
    private final double z;
    private final double radius;
    private final double radiusSquared;
    private final int rateQuarters;

    /**
     * @param owner        the owning player's UUID
     * @param x            centre x (the owner's root vehicle feet position)
     * @param y            centre y
     * @param z            centre z
     * @param radius       radius in blocks; must be finite and positive
     * @param rateQuarters the field's rate in quarter-steps; must be positive
     * @throws IllegalArgumentException if a coordinate is not finite, the radius is not finite and positive, or
     *                                  the rate is not positive
     */
    public Field(UUID owner, double x, double y, double z, double radius, int rateQuarters) {
        this.owner = Objects.requireNonNull(owner, "owner");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("centre must be finite: " + x + ", " + y + ", " + z);
        }
        if (!Double.isFinite(radius) || radius <= 0.0) {
            throw new IllegalArgumentException("radius must be finite and positive: " + radius);
        }
        if (rateQuarters <= 0) {
            throw new IllegalArgumentException("rate in quarters must be positive: " + rateQuarters);
        }
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.radiusSquared = radius * radius;
        this.rateQuarters = rateQuarters;
    }

    public UUID owner() {
        return owner;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public double radius() {
        return radius;
    }

    /** {@code radius * radius}, the value membership compares against. */
    public double radiusSquared() {
        return radiusSquared;
    }

    public int rateQuarters() {
        return rateQuarters;
    }

    /** Squared 3D distance from the centre to the point. */
    public double distanceSquared(double px, double py, double pz) {
        double dx = px - x;
        double dy = py - y;
        double dz = pz - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** True when the point is inside the sphere or exactly on its edge. A NaN coordinate is never inside. */
    public boolean contains(double px, double py, double pz) {
        return distanceSquared(px, py, pz) <= radiusSquared;
    }

    /** True when the centre of block ({@code bx, by, bz}) is inside, that is the point (bx+0.5, by+0.5, bz+0.5). */
    public boolean containsBlock(int bx, int by, int bz) {
        return contains(bx + 0.5, by + 0.5, bz + 0.5);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Field f
                && owner.equals(f.owner)
                && Double.compare(x, f.x) == 0
                && Double.compare(y, f.y) == 0
                && Double.compare(z, f.z) == 0
                && Double.compare(radius, f.radius) == 0
                && rateQuarters == f.rateQuarters;
    }

    @Override
    public int hashCode() {
        return Objects.hash(owner, x, y, z, radius, rateQuarters);
    }

    @Override
    public String toString() {
        return "Field[owner=" + owner + ", centre=(" + x + ", " + y + ", " + z + "), radius=" + radius
                + ", rateQuarters=" + rateQuarters + "]";
    }
}
