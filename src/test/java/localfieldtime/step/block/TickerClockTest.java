package localfieldtime.step.block;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class TickerClockTest {
    @Test
    void stepsFollowTheQuarterStepClock() {
        TickerClock quarter = new TickerClock();
        int[] steps = new int[8];
        for (int i = 0; i < 8; i++) {
            steps[i] = quarter.advance(1, 100 + i);
        }
        assertArrayEquals(new int[] {0, 0, 0, 1, 0, 0, 0, 1}, steps);

        TickerClock fast = new TickerClock();
        for (int i = 0; i < 5; i++) {
            assertEquals(4, fast.advance(16, 100 + i));
        }
    }

    @Test
    void eightyTicksGiveTwentyEightyAndThreeHundredTwentySteps() {
        int[] rates = {1, 4, 16};
        int[] expected = {20, 80, 320};
        for (int r = 0; r < rates.length; r++) {
            TickerClock c = new TickerClock();
            int total = 0;
            for (int t = 0; t < 80; t++) {
                total += c.advance(rates[r], t);
            }
            assertEquals(expected[r], total, "rate " + rates[r]);
        }
    }

    @Test
    void localTimeStartsAtGameTimeAndAdvancesOnePerStep() {
        TickerClock c = new TickerClock();
        assertEquals(4, c.advance(16, 1000));
        assertEquals(1000, c.base()); // steps of tick 1000 see 1000, 1001, 1002, 1003
        assertEquals(1004, c.next());
        assertEquals(4, c.advance(16, 1001));
        assertEquals(1004, c.base()); // game time 1001, local time 1004..1007
        assertEquals(1008, c.next());
    }

    @Test
    void localTimeAtNormalRateEqualsGameTime() {
        TickerClock c = new TickerClock();
        for (long t = 500; t < 600; t++) {
            assertEquals(1, c.advance(4, t));
            assertEquals(t, c.base());
        }
    }

    @Test
    void slowLocalTimeIsConsecutivePerStep() {
        TickerClock c = new TickerClock();
        long last = -1;
        int steps = 0;
        for (long t = 0; t < 400; t++) {
            int s = c.advance(1, t);
            if (s == 1) {
                if (last >= 0) {
                    assertEquals(last + 1, c.base(), "consecutive local times at game time " + t);
                }
                last = c.base();
                steps++;
            } else {
                assertEquals(c.next(), c.base(), "no step, no advance at game time " + t);
            }
        }
        assertEquals(100, steps);
        assertEquals(99, last); // 100 steps from local time 0
    }

    @Test
    void phaseCarriesAcrossRateChanges() {
        TickerClock c = new TickerClock();
        assertEquals(0, c.advance(3, 0)); // phase 3
        assertEquals(3, c.phase());
        assertEquals(1, c.advance(2, 1)); // 3 + 2 = 5: one step, phase 1
        assertEquals(1, c.phase());
        assertEquals(4, c.advance(15, 2)); // 1 + 15 = 16: four steps, phase 0
        assertEquals(0, c.phase());
    }

    @Test
    void clockCanStartAtAGivenPhase() {
        TickerClock c = new TickerClock(3);
        assertEquals(3, c.phase());
        assertEquals(1, c.advance(1, 50)); // 3 + 1 = 4: one step at once, phase 0
        assertEquals(0, c.phase());
        assertEquals(50, c.base());
        TickerClock half = new TickerClock(2);
        assertEquals(1, half.advance(2, 7));
        assertEquals(0, half.advance(2, 8));
        assertThrows(IllegalArgumentException.class, () -> new TickerClock(4));
        assertThrows(IllegalArgumentException.class, () -> new TickerClock(-1));
    }

    @Test
    void invalidRateLeavesTheClockUnchanged() {
        TickerClock c = new TickerClock();
        c.advance(3, 10);
        long next = c.next();
        assertThrows(IllegalArgumentException.class, () -> c.advance(0, 11));
        assertEquals(3, c.phase());
        assertEquals(next, c.next());
    }
}
