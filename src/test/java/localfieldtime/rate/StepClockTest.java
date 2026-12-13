package localfieldtime.rate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import localfieldtime.AllocationProbe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StepClockTest {
    private static int[] run(StepClock clock, int rate, int ticks) {
        int[] steps = new int[ticks];
        for (int i = 0; i < ticks; i++) {
            steps[i] = clock.advance(rate);
        }
        return steps;
    }

    private static long total(int rate, int ticks) {
        StepClock clock = new StepClock();
        long sum = 0;
        for (int i = 0; i < ticks; i++) {
            sum += clock.advance(rate);
        }
        return sum;
    }

    @Test
    void quarterSpeedFromZeroIsZeroZeroZeroOne() {
        assertArrayEquals(new int[] {0, 0, 0, 1, 0, 0, 0, 1}, run(new StepClock(), 1, 8));
    }

    @Test
    void fourTimesIsFourEveryTick() {
        assertArrayEquals(new int[] {4, 4, 4, 4, 4}, run(new StepClock(), 16, 5));
    }

    @Test
    void normalSpeedIsOneEveryTickWithPhaseUnchanged() {
        for (int phase = 0; phase < 4; phase++) {
            StepClock clock = new StepClock(phase);
            for (int i = 0; i < 10; i++) {
                assertEquals(1, clock.advance(4));
                assertEquals(phase, clock.phase());
            }
        }
    }

    @Test
    void twoAndAHalfIsTwoThreeTwoThree() {
        assertArrayEquals(new int[] {2, 3, 2, 3, 2, 3}, run(new StepClock(), 10, 6));
    }

    @Test
    void eightyTicksGiveExactTotals() {
        assertEquals(20, total(1, 80));
        assertEquals(80, total(4, 80));
        assertEquals(320, total(16, 80));
    }

    @Test
    void phaseIsCarriedAcrossRateChanges() {
        StepClock clock = new StepClock();
        assertArrayEquals(new int[] {0, 0, 0}, run(clock, 1, 3)); // 3/4 of a step accumulated
        assertEquals(3, clock.phase());
        assertEquals(2, clock.advance(8));  // 3 + 8 = 11 -> 2 steps, phase 3
        assertEquals(3, clock.phase());
        assertEquals(1, clock.advance(1));  // 3 + 1 = 4 -> the carried progress completes a step
        assertEquals(0, clock.phase());
        assertEquals(2, clock.advance(10)); // 0 + 10 -> 2, phase 2
        assertEquals(1, clock.advance(4));  // normal speed keeps phase 2
        assertEquals(2, clock.phase());
        assertEquals(1, clock.advance(2));  // 2 + 2 = 4 -> 1, phase 0
        assertEquals(0, clock.phase());
    }

    @Test
    void totalsNeverLoseFractionalProgressAcrossChanges() {
        // Total steps always equal floor(total quarters / 4) when starting at phase 0.
        int[] rates = {1, 2, 3, 5, 10, 16, 33, 1, 7, 2048, 6, 1};
        StepClock clock = new StepClock();
        long quarters = 0;
        long steps = 0;
        for (int round = 0; round < 50; round++) {
            for (int rate : rates) {
                quarters += rate;
                steps += clock.advance(rate);
                assertEquals(quarters / 4, steps);
                assertEquals(quarters % 4, clock.phase());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -4, Integer.MIN_VALUE})
    void nonPositiveRatesAreRejected(int rate) {
        StepClock clock = new StepClock(2);
        assertThrows(IllegalArgumentException.class, () -> clock.advance(rate));
        assertEquals(2, clock.phase(), "a rejected call must not change the phase");
        assertThrows(IllegalArgumentException.class, () -> StepClock.steps(0, rate));
        assertThrows(IllegalArgumentException.class, () -> StepClock.nextPhase(0, rate));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 4, 5, Integer.MAX_VALUE})
    void invalidPhasesAreRejected(int phase) {
        assertThrows(IllegalArgumentException.class, () -> new StepClock(phase));
        assertThrows(IllegalArgumentException.class, () -> StepClock.steps(phase, 4));
        assertThrows(IllegalArgumentException.class, () -> StepClock.nextPhase(phase, 4));
    }

    @Test
    void staticFormMatchesTheDesignFormula() {
        for (int phase = 0; phase < 4; phase++) {
            for (int rate = 1; rate <= 2048; rate++) {
                int units = phase + rate;
                assertEquals(units / 4, StepClock.steps(phase, rate));
                assertEquals(units % 4, StepClock.nextPhase(phase, rate));
            }
        }
    }

    @Test
    void hugeRatesDoNotOverflow() {
        long units = 3L + Integer.MAX_VALUE;
        assertEquals(units / 4, StepClock.steps(3, Integer.MAX_VALUE));
        assertEquals(units % 4, StepClock.nextPhase(3, Integer.MAX_VALUE));
    }

    @Test
    void resetDiscardsFractionalProgress() {
        StepClock clock = new StepClock(3);
        clock.reset();
        assertEquals(0, clock.phase());
    }

    @Test
    void advanceDoesNotAllocate() {
        StepClock clock = new StepClock();
        long[] sink = new long[2];
        // One allocation per call would be at least 16 MB; allow a little for the measurement itself.
        AllocationProbe.assertAllocatesLessThan(64 * 1024, 100_000, 1_000_000,
                () -> sink[0] += clock.advance(1 + (int) (sink[1]++ & 63)));
        assertTrue(sink[0] > 0);
    }
}
