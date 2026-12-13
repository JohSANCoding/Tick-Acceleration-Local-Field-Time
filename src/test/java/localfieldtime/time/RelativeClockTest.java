package localfieldtime.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import localfieldtime.rate.StepClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RelativeClockTest {
    /** The preset rates and normal speed, in quarters. */
    static final int[] RATES = {1, 2, 4, 8, 16, 32};

    @Test
    void everyPairAveragesToTheRatioOverAFullCycle() {
        for (int rate : RATES) {
            for (int base : RATES) {
                RelativeClock clock = new RelativeClock();
                int total = 0;
                int max = 0;
                for (int tick = 0; tick < base; tick++) {
                    int steps = clock.advance(rate, base);
                    total += steps;
                    max = Math.max(max, steps);
                    assertTrue(clock.phase() >= 0 && clock.phase() < base, rate + "/" + base);
                }
                String pair = "rate " + rate + " against " + base;
                assertEquals(rate, total, pair + ": steps in " + base + " ticks"); // average rate / base per tick
                assertEquals(0, clock.phase(), pair + ": back at phase 0 after a full cycle");
                assertTrue(max <= (rate + base - 1) / base, pair + ": spread evenly");
                if (rate < base) {
                    assertTrue(max <= 1, pair + ": a slower target never takes two steps in one tick");
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 5, 8, 16, 32, 2048})
    void againstBaseFourItIsTheServerClock(int rate) {
        RelativeClock relative = new RelativeClock();
        StepClock server = new StepClock();
        for (int tick = 0; tick < 64; tick++) {
            assertEquals(server.advance(rate), relative.advance(rate, 4), "tick " + tick);
            assertEquals(server.phase(), relative.phase());
        }
    }

    @Test
    void aChangeOfBaseConvertsThePhase() {
        RelativeClock clock = new RelativeClock();
        clock.advance(4, 16);
        clock.advance(4, 16);
        clock.advance(4, 16);
        assertEquals(12, clock.phase());
        assertEquals(0, clock.advance(4, 32), "converted to 24: 24 + 4 < 32");
        assertEquals(28, clock.phase());
        assertEquals(1, clock.advance(4, 32), "the step falls where it would have at 16");
        assertEquals(0, clock.phase());
        clock.advance(4, 32);
        clock.advance(4, 32);
        assertEquals(8, clock.phase());
        assertEquals(4, clock.advance(4, 1), "converted to 0: 0 + 4 against 1");
        assertEquals(0, clock.phase());
        assertEquals(0, clock.advance(1, 2));
        assertEquals(1, clock.phase());
        assertEquals(1, clock.advance(1, 2), "same base: phase kept");
        clock.advance(1, 4);
        clock.reset();
        assertEquals(0, clock.phase());
        assertEquals(4, clock.base());
    }

    @Test
    void convertPhaseRoundsDownAndStaysInRange() {
        assertEquals(24, RelativeClock.convertPhase(12, 16, 32), "exact when the base doubles");
        assertEquals(3, RelativeClock.convertPhase(12, 16, 4));
        assertEquals(3, RelativeClock.convertPhase(13, 16, 4), "13/16 rounds down to 3/4");
        assertEquals(0, RelativeClock.convertPhase(0, 4, 32));
        for (int oldBase : RATES) {
            for (int newBase : RATES) {
                for (int phase = 0; phase < oldBase; phase++) {
                    int converted = RelativeClock.convertPhase(phase, oldBase, newBase);
                    assertTrue(converted >= 0 && converted < newBase, phase + "/" + oldBase + " to " + newBase);
                    double before = (double) phase / oldBase;
                    double after = (double) converted / newBase;
                    assertTrue(after <= before + 1e-12, "never ahead");
                    assertTrue(before - after < 1.0 / newBase, "behind by less than one quarter at the new base");
                    if (newBase % oldBase == 0) {
                        assertEquals(before, after, 1e-12, "exact when the client gets faster");
                    }
                }
            }
        }
        assertThrows(IllegalArgumentException.class, () -> RelativeClock.convertPhase(4, 4, 8));
        assertThrows(IllegalArgumentException.class, () -> RelativeClock.convertPhase(0, 0, 8));
    }

    /** The client's world-time advance runs 4 / clientRate times per client tick on average. */
    @Test
    void worldTimeRunsAtTheServersPace() {
        for (int clientRate : RATES) {
            RelativeClock time = new RelativeClock();
            int ticks = 4 * 32;
            int calls = 0;
            for (int i = 0; i < ticks; i++) {
                int n = time.advance(ClientRate.NORMAL, clientRate);
                assertTrue(n >= 0 && n <= 4, "calls in one tick at " + clientRate + ": " + n);
                calls += n;
            }
            assertEquals(ticks * 4 / clientRate, calls, "calls in " + ticks + " client ticks at " + clientRate);
            // In real time: client ticks per second are 5 * clientRate, so calls per second are 20.
            assertEquals(20.0, calls / (ticks / (5.0 * clientRate)), 1e-9, "per second at " + clientRate);
        }
    }

    @Test
    void rejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> RelativeClock.steps(4, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> RelativeClock.steps(0, 0, 4));
        assertThrows(IllegalArgumentException.class, () -> RelativeClock.steps(0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new RelativeClock().advance(1, -1));
        assertEquals(Integer.MAX_VALUE / 32 + 1, RelativeClock.steps(31, Integer.MAX_VALUE, 32), "no overflow");
    }
}
