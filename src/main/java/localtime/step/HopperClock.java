package localtime.step;

/**
 * The hopper transfer-cooldown synchronisation of {@code HopperBlockEntity} on local clocks (Local-Time.md, page 4,
 * "Audit absolute-time comparisons, including hopper synchronization").
 *
 * <p><b>Vanilla.</b> When hopper A pushes an item into an empty hopper B, B's cooldown becomes 7 instead of 8 if
 * {@code B.tickedGameTime >= A.tickedGameTime}, that is, if B has already taken its tick in the current game tick.
 * This makes the item leave B the same number of game ticks after it arrived, whichever of the two ticks first. Both
 * {@code HopperBlockEntity.tryMoveInItem} and NeoForge's {@code VanillaInventoryCodeHooks.insertStack} make this
 * comparison.
 *
 * <p><b>Local clocks.</b> Inside a field a hopper takes several steps in one game tick, in interleaved rounds, so every
 * step sees the same game time and the vanilla comparison would treat "B stepped in round 1" like "B stepped in round
 * 3". The adapted question is: has B already taken the step that covers A's current step? Within one game tick, steps
 * run in round order, so B has if B's last step was in this game tick and either its round is at least A's round or B
 * has no steps left in this game tick (its last step covers the rest of the tick). Two keys express that, so each
 * hopper's {@code tickedGameTime} read is replaced by one key and vanilla's own {@code >=} decides:
 *
 * <pre>
 * sourceKey(t, round)              = t * SPAN + round
 * destinationKey(t, round, earned) = t * SPAN + (round &gt;= earned ? SPAN - 1 : round)
 * </pre>
 *
 * <p><b>Vanilla is preserved without a field.</b> Then every step is round 1 of 1, so the keys are
 * {@code t_B * SPAN + SPAN - 1} and {@code t_A * SPAN + 1}; since {@code 1 <= SPAN - 1 < SPAN}, the first is at least
 * the second exactly when {@code t_B >= t_A}. The stored {@code tickedGameTime} itself keeps vanilla's value, so every
 * other reader of {@code getLastUpdateTime()} sees game time.
 *
 * <p>Rounds are at most 512 (2048 quarter-steps, {@code Rates.HARD_LIMIT}), below {@link #SPAN}. Game times up to
 * 2^51 (about 3.5 million years of ticks) cannot overflow.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class HopperClock {
    /** Room for one game tick's rounds. Larger than any round (at most 512). */
    public static final long SPAN = 4096;

    private HopperClock() {
    }

    /** Key of the hopper that is pushing: its game time and the round of the step it is taking now. */
    public static long sourceKey(long gameTime, int round) {
        return gameTime * SPAN + clamp(round);
    }

    /**
     * Key of the hopper receiving the item: the game time and round of its last step, and how many steps it earned in
     * that game tick. A hopper whose last step was its final one of that game tick ranks after every round of the
     * tick.
     */
    public static long destinationKey(long gameTime, int round, int earnedSteps) {
        return gameTime * SPAN + (round >= earnedSteps ? SPAN - 1 : clamp(round));
    }

    private static long clamp(int round) {
        return Math.max(0, Math.min(round, SPAN - 2));
    }
}
