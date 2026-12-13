package localfieldtime.step;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import localfieldtime.field.Field;
import localfieldtime.step.block.TickerClock;
import org.junit.jupiter.api.Test;

class FieldClocksTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    private static Field field(UUID owner, int rateQuarters) {
        return new Field(owner, 0, 64, 0, 8, rateQuarters);
    }

    @Test
    void newFieldStartsAtZeroAndAdvancesByItsRateOncePerTick() {
        FieldClocks clocks = new FieldClocks();
        int[] before = new int[8];
        int[] after = new int[8];
        for (int t = 0; t < 8; t++) {
            clocks.tick(List.of(field(A, 1)), true);
            before[t] = clocks.phaseBefore(A);
            after[t] = clocks.phase(A);
        }
        assertArrayEquals(new int[] {0, 1, 2, 3, 0, 1, 2, 3}, before);
        assertArrayEquals(new int[] {1, 2, 3, 0, 1, 2, 3, 0}, after);
    }

    /** The field's cumulative local steps before each tick, frozen ticks adding none, reset with the clock. */
    @Test
    void elapsedStepsCountTheFieldsLocalTime() {
        FieldClocks clocks = new FieldClocks();
        long[] before = new long[6];
        for (int t = 0; t < 6; t++) {
            clocks.tick(List.of(field(A, 6)), t != 3); // tick 3 frozen
            before[t] = clocks.elapsedBefore(A);
        }
        // 6 quarters: steps 1, 2, 1, (frozen: 0), 2, 1 -> before each tick 0, 1, 3, 4, 4, 6
        assertArrayEquals(new long[] {0, 1, 3, 4, 4, 6}, before);
        clocks.tick(List.of(field(B, 16)), true); // A leaves the index: its clock and local time are dropped
        clocks.tick(List.of(field(A, 16), field(B, 16)), true);
        assertEquals(0, clocks.elapsedBefore(A), "a new clock starts its local time at 0");
        assertEquals(4, clocks.elapsedBefore(B));
    }

    @Test
    void stepsAreWhatTheFieldEarnsThisTick() {
        FieldClocks clocks = new FieldClocks();
        int[] quarter = new int[8];
        for (int t = 0; t < 8; t++) {
            clocks.tick(List.of(field(A, 1)), true);
            quarter[t] = clocks.steps(field(A, 1));
        }
        assertArrayEquals(new int[] {0, 0, 0, 1, 0, 0, 0, 1}, quarter);
        clocks.tick(List.of(field(A, 16)), true);
        assertEquals(4, clocks.steps(field(A, 16)));
        clocks.tick(List.of(field(A, 6)), true); // phase 0 + 6: 1 step, phase 2
        assertEquals(1, clocks.steps(field(A, 6)));
        clocks.tick(List.of(field(A, 6)), true); // 2 + 6 = 8: 2 steps
        assertEquals(2, clocks.steps(field(A, 6)));
        assertEquals(0, clocks.steps(field(B, 1)), "no clock: phase 0");
    }

    @Test
    void frozenTickAdvancesNothing() {
        FieldClocks clocks = new FieldClocks();
        clocks.tick(List.of(field(A, 2)), true); // 0 -> 2
        clocks.tick(List.of(field(A, 2)), false);
        assertEquals(2, clocks.phaseBefore(A));
        assertEquals(2, clocks.phase(A));
        clocks.tick(List.of(field(A, 2)), true);
        assertEquals(2, clocks.phaseBefore(A));
        assertEquals(0, clocks.phase(A));
    }

    @Test
    void phaseIsKeptAcrossRateChanges() {
        FieldClocks clocks = new FieldClocks();
        clocks.tick(List.of(field(A, 1)), true); // 1
        clocks.tick(List.of(field(A, 2)), true); // 1 + 2 = 3
        assertEquals(1, clocks.phaseBefore(A));
        assertEquals(3, clocks.phase(A));
        clocks.tick(List.of(field(A, 17)), true); // 3 + 17 = 20: phase 0
        assertEquals(0, clocks.phase(A));
    }

    @Test
    void ownerWithoutAFieldIsDroppedAndRestartsAtZero() {
        FieldClocks clocks = new FieldClocks();
        clocks.tick(List.of(field(A, 1), field(B, 3)), true);
        assertEquals(3, clocks.phase(B));
        clocks.tick(List.of(field(A, 1)), true);
        assertFalse(clocks.has(B));
        assertEquals(1, clocks.size());
        assertEquals(0, clocks.phaseBefore(B), "no clock: phase 0");
        assertEquals(2, clocks.phase(A), "the other owner keeps its phase");
        clocks.tick(List.of(field(A, 1), field(B, 3)), true);
        assertTrue(clocks.has(B));
        assertEquals(0, clocks.phaseBefore(B));
        assertEquals(3, clocks.phase(B));
    }

    @Test
    void eachFieldHasItsOwnPhase() {
        FieldClocks clocks = new FieldClocks();
        for (int t = 0; t < 3; t++) {
            clocks.tick(List.of(field(A, 1), field(B, 2)), true);
        }
        assertEquals(3, clocks.phase(A));
        assertEquals(2, clocks.phase(B));
    }

    /**
     * The use in BlockEntityStepper: a ticker clock created at any tick, at the field's phase before that tick's
     * advance, earns the same steps on every tick as one created earlier, at fractional rates and across a rate
     * change.
     */
    @Test
    void tickerClocksStartedAtTheFieldPhaseStayInStep() {
        int[] rates = {1, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 6, 6, 1, 1, 1, 1, 1, 1};
        for (int start = 1; start < rates.length; start++) {
            FieldClocks clocks = new FieldClocks();
            TickerClock early = null;
            TickerClock late = null;
            for (int t = 0; t < rates.length; t++) {
                clocks.tick(List.of(field(A, rates[t])), true);
                if (early == null) {
                    early = new TickerClock(clocks.phaseBefore(A));
                }
                if (t == start) {
                    late = new TickerClock(clocks.phaseBefore(A));
                }
                int e = early.advance(rates[t], t);
                if (late != null) {
                    int l = late.advance(rates[t], t);
                    assertEquals(e, l, "steps at tick " + t + " for a clock created at tick " + start);
                    assertEquals(early.phase(), late.phase(), "phase at tick " + t);
                }
                assertEquals(clocks.phase(A), early.phase(), "ticker phase equals the field phase at tick " + t);
            }
        }
    }

    /** Why tickers use the field's clock: own clocks started at phase 0 one tick apart never step together at 1/4x. */
    @Test
    void clocksStartedAtPhaseZeroOneTickApartWouldNotShareTicks() {
        TickerClock first = new TickerClock();
        first.advance(1, 0);
        TickerClock second = new TickerClock();
        for (int t = 1; t < 40; t++) {
            int a = first.advance(1, t);
            int b = second.advance(1, t);
            assertFalse(a == 1 && b == 1, "both stepped at tick " + t);
        }
    }
}
