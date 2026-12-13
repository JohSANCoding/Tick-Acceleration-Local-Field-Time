package localtime.step.world;

import localtime.step.FieldClocks;

/**
 * The two decisions of unit W4b, from the steps the governing field of a block position earns this tick
 * ({@link FieldClocks#steps}), or {@link #NOT_COVERED} for a position outside every field.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
final class RandomTickRule {
    /** Steps value for a position that no field covers. */
    static final int NOT_COVERED = -1;

    private RandomTickRule() {
    }

    /**
     * Whether vanilla's ordinary draw (round one) runs its callbacks: rejected only inside a field that earns zero
     * steps this tick; outside every field it always runs.
     */
    static boolean ordinaryRuns(int steps) {
        return steps != 0;
    }

    /**
     * Whether an extra draw in round {@code round} (2 or more) runs its callbacks: only inside a field that earns at
     * least {@code round} steps this tick.
     */
    static boolean extraRuns(int steps, int round) {
        return steps != NOT_COVERED && steps >= round;
    }

    /** Offsets (0 to 15) inside a 16x16x16 section from 12 uniform random bits, x in the low four. */
    static int offsetX(int bits) {
        return bits & 15;
    }

    static int offsetY(int bits) {
        return (bits >> 4) & 15;
    }

    static int offsetZ(int bits) {
        return (bits >> 8) & 15;
    }
}
