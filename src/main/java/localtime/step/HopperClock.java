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
 * {@link #LAST_GAME_TIME} (just under 2^51, about 3.5 million years of ticks) cannot overflow, and every key of such a
 * time stays below {@code Long.MAX_VALUE}.
 *
 * <p><b>Marked hoppers.</b> Another mod may store a value in {@code tickedGameTime} that is not a game time. Lithium's
 * sleeping hoppers do: a hopper put to sleep gets {@code Long.MAX_VALUE}, so that vanilla's comparison treats it as
 * "already ticked this tick" (cooldown 7), and Lithium then keeps it asleep for the rest of that tick. Such a value is
 * beyond {@link #LAST_GAME_TIME} and must not be multiplied (it would overflow to a negative key and reverse the
 * comparison). A marked source or destination saturates to {@code Long.MAX_VALUE}, which keeps the mark's meaning;
 * the hopper mixins first ask {@link #markedDestinationKey} for a marked destination, which keeps the mark's meaning
 * exactly where it is right (the destination takes one step this tick) and answers "not yet stepped" where the
 * destination takes no step or several steps this tick, as the keys above would for a hopper that has taken no step
 * yet in this tick.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class HopperClock {
    /** Room for one game tick's rounds. Larger than any round (at most 512). */
    public static final long SPAN = 4096;
    /** The largest {@code tickedGameTime} read as a game time; anything larger is another mod's mark. */
    public static final long LAST_GAME_TIME = (1L << 51) - 2;

    private HopperClock() {
    }

    /** Whether {@code tickedGameTime} is beyond any game time: another mod's mark, not a time (see the class doc). */
    public static boolean marked(long tickedGameTime) {
        return tickedGameTime > LAST_GAME_TIME;
    }

    /** Key of the hopper that is pushing: its game time and the round of the step it is taking now. */
    public static long sourceKey(long gameTime, int round) {
        if (marked(gameTime)) {
            return Long.MAX_VALUE;
        }
        return gameTime * SPAN + clamp(round);
    }

    /**
     * Key of the hopper receiving the item: the game time and round of its last step, and how many steps it earned in
     * that game tick. A hopper whose last step was its final one of that game tick ranks after every round of the
     * tick. A marked time ({@link #marked}) saturates to {@code Long.MAX_VALUE}.
     */
    public static long destinationKey(long gameTime, int round, int earnedSteps) {
        if (marked(gameTime)) {
            return Long.MAX_VALUE;
        }
        return gameTime * SPAN + (round >= earnedSteps ? SPAN - 1 : clamp(round));
    }

    /**
     * Key of a destination whose {@code tickedGameTime} is marked (a hopper another mod has put to sleep), given the
     * steps its position earns in the current game tick (1 outside every field). With exactly one step the mark keeps
     * its meaning ("already ticked": cooldown 7, the vanilla result whichever of the two hoppers ticks first). With no
     * step this tick (a slow field) or several (a fast field) the sleeping hopper has taken no step of this tick yet,
     * so it ranks before every source: cooldown 8, and its remaining steps of the tick count it down.
     */
    public static long markedDestinationKey(int stepsThisTick) {
        return stepsThisTick == 1 ? Long.MAX_VALUE : Long.MIN_VALUE;
    }

    private static long clamp(int round) {
        return Math.max(0, Math.min(round, SPAN - 2));
    }
}
