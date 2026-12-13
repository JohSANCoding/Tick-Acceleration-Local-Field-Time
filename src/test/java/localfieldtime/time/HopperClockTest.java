package localfieldtime.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HopperClockTest {
    /** The adapted vanilla test: destination key at least the source key means cooldown 7, else 8. */
    private static boolean alreadyStepped(long destTime, int destRound, int destEarned, long srcTime, int srcRound) {
        return HopperClock.destinationKey(destTime, destRound, destEarned) >= HopperClock.sourceKey(srcTime, srcRound);
    }

    @Test
    void withoutAFieldTheResultIsVanillas() {
        // Outside a planned step every step is round 1 of 1.
        long[] times = {0, 1, 2, 19, 20, 21, 1_000_000, 123_456_789_012L, (1L << 40) + 5};
        for (long d : times) {
            for (long s : times) {
                assertEquals(d >= s, alreadyStepped(d, 1, 1, s, 1), "dest " + d + " source " + s);
            }
        }
    }

    @Test
    void neverTickedDestinationMatchesVanillaAtGameTimeZero() {
        // A hopper that never ticked has tickedGameTime 0 and the mixin's defaults (round 1 of 1).
        assertTrue(alreadyStepped(0, 1, 1, 0, 1));
        assertFalse(alreadyStepped(0, 1, 1, 5, 1));
    }

    @Test
    void sameRateHoppersCompareRoundsLikeVanillaComparesTicks() {
        // Both at 4x in game tick 10: round k of tick 10 corresponds to vanilla tick 4*10 + k.
        for (int dRound = 1; dRound <= 4; dRound++) {
            for (int sRound = 1; sRound <= 4; sRound++) {
                boolean vanilla = (40 + dRound) >= (40 + sRound);
                assertEquals(vanilla, alreadyStepped(10, dRound, 4, 10, sRound), dRound + " vs " + sRound);
            }
        }
        // Destination stepped last in an earlier tick: never already stepped.
        assertFalse(alreadyStepped(9, 4, 4, 10, 1));
    }

    @Test
    void destinationWithNoStepsLeftCoversTheRestOfTheTick() {
        // Normal-speed destination stepped in round 1 of tick 10; a 4x source pushes in round 3 of tick 10.
        assertTrue(alreadyStepped(10, 1, 1, 10, 3));
        // 4x destination finished its four steps; an 8x source pushes in round 6.
        assertTrue(alreadyStepped(10, 4, 4, 10, 6));
        // 4x destination has done round 2 of 4; source pushes in round 3: not yet.
        assertFalse(alreadyStepped(10, 2, 4, 10, 3));
    }

    @Test
    void slowDestinationThatDidNotStepThisTickHasNotStepped() {
        assertFalse(alreadyStepped(8, 1, 1, 10, 1));
    }

    @Test
    void markedTimeSaturatesInsteadOfOverflowing() {
        // Lithium puts Long.MAX_VALUE in a sleeping hopper's tickedGameTime: vanilla reads it as "already ticked".
        long mark = Long.MAX_VALUE;
        assertTrue(HopperClock.marked(mark));
        assertFalse(HopperClock.marked(HopperClock.LAST_GAME_TIME));
        assertTrue(HopperClock.marked(HopperClock.LAST_GAME_TIME + 1));
        for (int round = 1; round <= 4; round++) {
            assertTrue(alreadyStepped(mark, round, 4, 123_456L, 2), "round " + round);
            assertTrue(alreadyStepped(mark, 1, 1, HopperClock.LAST_GAME_TIME, 512));
        }
        // Both marked: vanilla's MAX >= MAX.
        assertTrue(alreadyStepped(mark, 1, 1, mark, 1));
        // A marked source ranks after every real destination, as MAX does in vanilla.
        assertFalse(alreadyStepped(HopperClock.LAST_GAME_TIME, 1, 1, mark, 1));
    }

    @Test
    void markedDestinationIsAlreadySteppedOnlyWhenItTakesOneStepThisTick() {
        long[] sources = {HopperClock.sourceKey(0, 1), HopperClock.sourceKey(10, 3),
                HopperClock.sourceKey(HopperClock.LAST_GAME_TIME, 512)};
        for (long source : sources) {
            assertTrue(HopperClock.markedDestinationKey(1) >= source, "one step: vanilla's cooldown 7");
            assertFalse(HopperClock.markedDestinationKey(0) >= source, "slow field, no step this tick: 8");
            assertFalse(HopperClock.markedDestinationKey(4) >= source, "fast field, steps still to take: 8");
        }
    }

    @Test
    void largestRoundStaysBelowTheFinishedMarker() {
        assertFalse(alreadyStepped(10, 511, 512, 10, 512));
        assertTrue(alreadyStepped(10, 512, 512, 10, 512));
        assertTrue(HopperClock.sourceKey(10, 512) < HopperClock.sourceKey(11, 1));
    }
}
