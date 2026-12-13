package localfieldtime.time;

import localfieldtime.step.RoundScheduler;

/**
 * Round keys for the piston push cap: vanilla clears an entity's per-tick push of 0.51 per axis when the game time
 * differs from {@code pistonDeltasGameTime}, so in a fast field later rounds would find the cap used up and the moving
 * block would extend into the entity. In an extra round the read becomes {@code ~(t * SPAN + r)}, negative and unique
 * per (tick, round); otherwise it is the game time. {@code pistonDeltasGameTime} is only compared for equality. Pure.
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
