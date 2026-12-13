package localtime.time;

import localtime.step.RoundScheduler;

/**
 * The per-tick piston push cap of {@code Entity.limitPistonMovement} on local clocks.
 *
 * <p><b>Vanilla.</b> An entity keeps {@code pistonDeltas}, the distance pistons have pushed it per axis, each clamped to
 * &plusmn;0.51, and clears them when {@code level.getGameTime() != pistonDeltasGameTime} (then stores the new time). So
 * all piston pushes on one entity within one game tick share a cap of 0.51 per axis. A moving piston block advances
 * 0.5 per call and pushes by at most 0.51, so in vanilla one call per game tick always fits the cap.
 *
 * <p><b>Local clocks.</b> In a fast field the moving block is called several times in one game tick, in rounds 1 to N.
 * With vanilla's key the later rounds find the cap used up, the entity stays put and the block finishes extending into
 * it. The adapted rule: the cap is shared by all piston pushes on an entity within one simulation round and resets on a
 * new (game tick, round) pair. The mixin replaces the {@code getGameTime()} read in {@code limitPistonMovement} by
 * {@link #key}: unchanged in round one (and with no field, and on the client), so vanilla is preserved there; in an
 * extra round {@code r >= 2} a negative value, different for every (game tick, round) pair, which no real game time
 * can equal:
 *
 * <pre>
 * key(t, r) = ~(t * SPAN + r)     for r &gt;= 2 and 0 &lt;= t &lt;= LAST_GAME_TIME
 * key(t, r) = t                   otherwise
 * </pre>
 *
 * <p>{@code t * SPAN + r} lies in {@code [2, Long.MAX_VALUE - 4096]} for such {@code t} and {@code 2 <= r < SPAN}
 * ({@link HopperClock#SPAN}, {@link HopperClock#LAST_GAME_TIME}), so its complement is negative, and distinct pairs
 * give distinct keys. {@code pistonDeltasGameTime} is only compared for equality with this read (and written from it),
 * so nothing else sees a key.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class PistonPushClock {
    private PistonPushClock() {
    }

    /**
     * The value {@code limitPistonMovement} compares with {@code pistonDeltasGameTime}.
     *
     * @param gameTime the level's game time (vanilla's read)
     * @param round the level-wide round being run: 2 or more during the extra rounds of this tick; 0
     *        ({@link RoundScheduler#NOT_RUNNING}) or 1 otherwise
     */
    public static long key(long gameTime, int round) {
        if (round < 2 || gameTime < 0 || gameTime > HopperClock.LAST_GAME_TIME) {
            return gameTime;
        }
        return ~(gameTime * HopperClock.SPAN + Math.min(round, HopperClock.SPAN - 1));
    }
}
