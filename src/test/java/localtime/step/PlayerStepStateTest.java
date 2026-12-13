package localtime.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlayerStepStateTest {
    private static final Object LEVEL = new Object();
    private static final Object OTHER = new Object();

    @Test
    void undecidedPlayerTakesOneStepAndHasNoPhase() {
        PlayerStepState s = new PlayerStepState();
        assertEquals(1, s.stepsAt(100, LEVEL));
        assertEquals(0, s.phaseAt(100, LEVEL));
        assertFalse(s.levelPathRan(100));
    }

    @Test
    void quarterRateFromPhaseZeroGivesZeroZeroZeroOne() {
        PlayerStepState s = new PlayerStepState();
        int[] expected = {0, 0, 0, 1, 0, 0, 0, 1};
        for (int t = 0; t < expected.length; t++) {
            assertTrue(s.decide(t, LEVEL, 1));
            assertEquals(expected[t], s.stepsAt(t, LEVEL), "tick " + t);
        }
    }

    @Test
    void totalsOverSixteenTicksMatchTheRate() {
        int[] rates = {1, 2, 8, 16, 32};
        int[] totals = {4, 8, 32, 64, 128};
        for (int r = 0; r < rates.length; r++) {
            PlayerStepState s = new PlayerStepState();
            int sum = 0;
            for (int t = 0; t < 16; t++) {
                s.decide(t, LEVEL, rates[r]);
                sum += s.stepsAt(t, LEVEL);
            }
            assertEquals(totals[r], sum, "rate " + rates[r]);
        }
    }

    @Test
    void onlyOneDecisionPerTick() {
        PlayerStepState s = new PlayerStepState();
        assertTrue(s.decide(5, LEVEL, 16));
        assertFalse(s.decide(5, OTHER, 1), "a second level's snapshot in the same tick must not decide again");
        assertFalse(s.hold(5, LEVEL));
        assertEquals(4, s.stepsAt(5, LEVEL));
    }

    @Test
    void decisionCountsOnlyForItsTickAndLevel() {
        PlayerStepState s = new PlayerStepState();
        s.decide(5, LEVEL, 16);
        assertEquals(4, s.stepsAt(5, LEVEL));
        assertEquals(1, s.stepsAt(6, LEVEL), "next tick without a decision");
        assertEquals(1, s.stepsAt(4, LEVEL));
        assertEquals(1, s.stepsAt(5, OTHER), "changed level after the snapshot");
    }

    @Test
    void phaseIsCarriedOnlyFromTheDirectlyPreviousTickInTheSameLevel() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 2); // 1/2x: 0 steps, phase 2
        assertEquals(2, s.phaseAt(0, LEVEL));
        assertEquals(2, s.phaseAt(1, LEVEL), "before the next snapshot");
        s.decide(1, LEVEL, 2);
        assertEquals(1, s.stepsAt(1, LEVEL));
        assertEquals(0, s.phaseAt(1, LEVEL));
        s.decide(2, LEVEL, 2); // phase 2 again
        // A gap of one tick without a decision (level had no snapshot covering the player): phase dropped.
        s.decide(4, LEVEL, 2);
        assertEquals(0, s.stepsAt(4, LEVEL), "phase 2 must not be carried over a gap");
        assertEquals(2, s.phaseAt(4, LEVEL));
        // A decision in another level: phase dropped.
        s.decide(5, OTHER, 2);
        assertEquals(0, s.stepsAt(5, OTHER));
        assertEquals(0, s.phaseAt(5, LEVEL), "phase is reported only for the level it belongs to");
    }

    @Test
    void ordinaryDecisionDropsThePhase() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 1);
        s.decide(1, LEVEL, 1);
        assertEquals(2, s.phaseAt(1, LEVEL));
        s.decide(2, LEVEL, 0);
        assertEquals(1, s.stepsAt(2, LEVEL));
        assertEquals(0, s.phaseAt(2, LEVEL));
        s.decide(3, LEVEL, 1);
        assertEquals(0, s.stepsAt(3, LEVEL));
        assertEquals(1, s.phaseAt(3, LEVEL));
    }

    @Test
    void holdKeepsThePhaseAndGivesOneStep() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 1);
        s.decide(1, LEVEL, 1);
        s.decide(2, LEVEL, 1); // phase 3
        for (int t = 3; t < 13; t++) {
            assertTrue(s.hold(t, LEVEL));
            assertEquals(1, s.stepsAt(t, LEVEL));
            assertEquals(3, s.phaseAt(t, LEVEL));
        }
        s.decide(13, LEVEL, 1);
        assertEquals(1, s.stepsAt(13, LEVEL), "the held phase 3 completes a step");
        assertEquals(0, s.phaseAt(13, LEVEL));
    }

    @Test
    void holdAfterAGapDropsThePhase() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 3);
        s.hold(2, LEVEL);
        assertEquals(0, s.phaseAt(2, LEVEL));
    }

    @Test
    void clearPhase() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 2);
        s.clearPhase();
        assertEquals(0, s.phaseAt(0, LEVEL));
        s.decide(1, LEVEL, 2);
        assertEquals(0, s.stepsAt(1, LEVEL));
    }

    @Test
    void levelPathMark() {
        PlayerStepState s = new PlayerStepState();
        s.markLevelPath(7);
        assertTrue(s.levelPathRan(7));
        assertFalse(s.levelPathRan(8));
    }

    @Test
    void negativeRateIsRejectedWithoutChange() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 16);
        assertThrows(IllegalArgumentException.class, () -> s.decide(1, LEVEL, -1));
        assertEquals(1, s.stepsAt(1, LEVEL));
        assertEquals(4, s.stepsAt(0, LEVEL));
    }

    @Test
    void tickCounterWrapsAround() {
        PlayerStepState s = new PlayerStepState();
        s.decide(Integer.MAX_VALUE, LEVEL, 2);
        s.decide(Integer.MAX_VALUE + 1, LEVEL, 2); // Integer.MIN_VALUE after overflow: phase carried
        assertEquals(1, s.stepsAt(Integer.MIN_VALUE, LEVEL));
    }
}
