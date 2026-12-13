package localfieldtime.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import localfieldtime.step.RoundScheduler;
import org.junit.jupiter.api.Test;

class PistonPushClockTest {
    private static final long[] TIMES = {0, 1, 2, 19, 20, 21, 1_000_000, 123_456_789_012L, (1L << 40) + 5,
            HopperClock.LAST_GAME_TIME - 1, HopperClock.LAST_GAME_TIME};

    @Test
    void roundOneAndNoStepperGiveTheGameTime() {
        for (long t : TIMES) {
            assertEquals(t, PistonPushClock.key(t, RoundScheduler.NOT_RUNNING), "no extra round, t " + t);
            assertEquals(t, PistonPushClock.key(t, 1), "round one, t " + t);
        }
    }

    @Test
    void extraRoundKeysAreNegativeAndDistinct() {
        int[] rounds = {2, 3, 4, 5, 8, 16, 100, 511, 512};
        Set<Long> seen = new HashSet<>();
        for (long t : TIMES) {
            for (int r : rounds) {
                long k = PistonPushClock.key(t, r);
                assertTrue(k < 0, "key of (" + t + ", " + r + ") is " + k);
                assertTrue(seen.add(k), "duplicate key for (" + t + ", " + r + ")");
            }
        }
    }

    @Test
    void extraRoundKeysNeverEqualAGameTimeOrTheirNeighbours() {
        // Consecutive rounds of one tick, the last round of a tick and round 2 of the next: all differ, and none equals
        // the round-one key (the game time) of either tick.
        long t = 24_000;
        Set<Long> keys = new HashSet<>();
        keys.add(PistonPushClock.key(t, 1));
        for (int r = 2; r <= 512; r++) {
            assertTrue(keys.add(PistonPushClock.key(t, r)), "round " + r);
        }
        assertTrue(keys.add(PistonPushClock.key(t + 1, 1)));
        assertTrue(keys.add(PistonPushClock.key(t + 1, 2)));
    }

    @Test
    void outOfRangeTimesKeepVanillasValue() {
        // Beyond the documented range the key would overflow; the read is then left as vanilla's.
        long[] odd = {-1, Long.MIN_VALUE, HopperClock.LAST_GAME_TIME + 1, Long.MAX_VALUE};
        for (long t : odd) {
            assertEquals(t, PistonPushClock.key(t, 3), "t " + t);
        }
    }
}
