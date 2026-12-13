package localfieldtime.time;

/**
 * Round keys for the hopper transfer cooldown: vanilla gives an empty destination cooldown 7 instead of 8 when
 * {@code destination.tickedGameTime >= source.tickedGameTime}. In a field both reads become keys of (game tick, round),
 * so vanilla's own {@code >=} asks whether the destination has taken the step that covers the source's step; without a
 * field the result equals vanilla's. A {@code tickedGameTime} beyond {@link #LAST_GAME_TIME} is another mod's mark
 * (Lithium's sleeping hopper), never multiplied. Pure.
 */
public final class HopperClock {
    /** Room for one game tick's rounds. Larger than any round (at most 512). */
    public static final long SPAN = 4096;
    /**
     * The largest {@code tickedGameTime} read as a game time; anything larger is another mod's mark. Keys of times up
     * to here cannot overflow.
     */
    public static final long LAST_GAME_TIME = (1L << 51) - 2;

    private HopperClock() {
    }

    /**
     * Whether {@code tickedGameTime} is beyond any game time: another mod's mark, not a time. Multiplying it would
     * overflow to a negative key and reverse the comparison.
     */
    public static boolean marked(long tickedGameTime) {
        return tickedGameTime > LAST_GAME_TIME;
    }

    /** Key of the hopper that is pushing: {@code gameTime * SPAN + round} of the step it is taking now. */
    public static long sourceKey(long gameTime, int round) {
        if (marked(gameTime)) {
            return Long.MAX_VALUE;
        }
        return gameTime * SPAN + clamp(round);
    }

    /**
     * Key of the hopper receiving the item, from the game time and round of its last step and the steps it earned in
     * that tick: {@code gameTime * SPAN + round}, or {@code + SPAN - 1} if that was its final step of the tick (it then
     * covers every later round). A marked time saturates to {@code Long.MAX_VALUE}.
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
