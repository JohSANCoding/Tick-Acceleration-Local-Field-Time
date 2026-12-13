package localtime.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlayerStepStateTest {
    private static final Object LEVEL = new Object();
    private static final Object OTHER = new Object();

    /** A decision committed at once, as when the player is still eligible at its first use. */
    private static void decideAndUse(PlayerStepState s, int tick, Object level, int rate) {
        s.decide(tick, level, rate, 0);
        s.resolve(tick, true);
    }

    @Test
    void undecidedPlayerTakesOneStepAndHasNoPhase() {
        PlayerStepState s = new PlayerStepState();
        assertEquals(1, s.stepsAt(100));
        assertEquals(0, s.phaseAt(100, LEVEL));
        assertFalse(s.levelPathRan(100));
        assertFalse(s.isPending(100));
        assertFalse(s.decidedAt(100));
    }

    @Test
    void quarterRateFromPhaseZeroGivesZeroZeroZeroOne() {
        PlayerStepState s = new PlayerStepState();
        int[] expected = {0, 0, 0, 1, 0, 0, 0, 1};
        for (int t = 0; t < expected.length; t++) {
            assertTrue(s.decide(t, LEVEL, 1, 0));
            assertEquals(expected[t], s.stepsAt(t), "preview, tick " + t);
            s.resolve(t, true);
            assertEquals(expected[t], s.stepsAt(t), "committed, tick " + t);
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
                decideAndUse(s, t, LEVEL, rates[r]);
                sum += s.stepsAt(t);
            }
            assertEquals(totals[r], sum, "rate " + rates[r]);
        }
    }

    @Test
    void onlyOneDecisionPerTick() {
        PlayerStepState s = new PlayerStepState();
        assertTrue(s.decide(5, LEVEL, 16, 0));
        assertFalse(s.decide(5, OTHER, 1, 0), "a second level's snapshot in the same tick must not decide again");
        assertFalse(s.hold(5, LEVEL, true, 0));
        assertEquals(4, s.stepsAt(5));
    }

    @Test
    void decisionCountsForItsTickInAnyLevel() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 5, LEVEL, 16);
        assertEquals(4, s.stepsAt(5), "the tick's decision holds wherever the player now is");
        assertEquals(1, s.stepsAt(6), "next tick without a decision");
        assertEquals(1, s.stepsAt(4));
        assertEquals(0, s.phaseAt(5, OTHER), "the phase stays with the level it was decided in");
    }

    @Test
    void previewDoesNotChangeTheStoredPhaseUntilCommitted() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 1); // phase 1
        assertTrue(s.decide(1, LEVEL, 1, 0)); // preview: 0 steps, phase 2
        assertTrue(s.isPending(1));
        assertFalse(s.isPending(2));
        assertEquals(0, s.stepsAt(1), "preview steps before the first use");
        assertEquals(1, s.phaseAt(1, LEVEL), "stored phase is unchanged by the preview");
        s.resolve(1, true);
        assertFalse(s.isPending(1));
        assertEquals(0, s.stepsAt(1));
        assertEquals(2, s.phaseAt(1, LEVEL), "committed");
        s.resolve(1, false);
        assertEquals(0, s.stepsAt(1), "a decision once used is final for the tick");
        assertEquals(2, s.phaseAt(1, LEVEL));
    }

    @Test
    void ineligibleAtFirstUseIsOrdinaryAndKeepsTheStoredPhase() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 1); // phase 1
        s.decide(1, LEVEL, 1, 0); // preview: 0 steps, phase 2
        s.resolve(1, false);
        assertEquals(1, s.stepsAt(1), "ordinary for the whole tick");
        assertEquals(1, s.phaseAt(1, LEVEL), "stored phase left as it was");
        s.resolve(1, true);
        assertEquals(1, s.stepsAt(1), "final after the first use");
        assertEquals(1, s.phaseAt(1, LEVEL));
        decideAndUse(s, 2, LEVEL, 1); // carries phase 1: 0 steps, phase 2
        assertEquals(0, s.stepsAt(2));
        assertEquals(2, s.phaseAt(2, LEVEL));
        // At 4x: 4 steps previewed, 1 if ineligible at first use.
        s.decide(3, LEVEL, 16, 0);
        assertEquals(4, s.stepsAt(3));
        s.resolve(3, false);
        assertEquals(1, s.stepsAt(3));
    }

    @Test
    void unusedPreviewLeavesTheStoredPhase() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 1); // phase 1
        s.decide(1, LEVEL, 1, 0); // never used
        s.decide(2, LEVEL, 1, 0); // carries the stored phase 1
        assertEquals(0, s.stepsAt(2));
        s.resolve(2, true);
        assertEquals(2, s.phaseAt(2, LEVEL));
    }

    @Test
    void resolveWithoutADecisionForTheTickDoesNothing() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 16, 0);
        s.resolve(1, false);
        assertTrue(s.isPending(0));
        assertEquals(1, s.stepsAt(1));
    }

    @Test
    void ordinaryDecisionAndHoldAreFinalAtOnce() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 0, 0);
        assertFalse(s.isPending(0));
        assertEquals(1, s.stepsAt(0));
        s.hold(1, LEVEL, true, 0);
        assertFalse(s.isPending(1));
        assertEquals(1, s.stepsAt(1));
    }

    @Test
    void phaseIsCarriedOnlyFromTheDirectlyPreviousTickInTheSameLevel() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 2); // 1/2x: 0 steps, phase 2
        assertEquals(2, s.phaseAt(0, LEVEL));
        assertEquals(2, s.phaseAt(1, LEVEL), "before the next snapshot");
        decideAndUse(s, 1, LEVEL, 2);
        assertEquals(1, s.stepsAt(1));
        assertEquals(0, s.phaseAt(1, LEVEL));
        decideAndUse(s, 2, LEVEL, 2); // phase 2 again
        // A gap of one tick without a decision (level had no snapshot covering the player): phase dropped.
        s.decide(4, LEVEL, 2, 0);
        assertEquals(0, s.stepsAt(4), "phase 2 must not be carried over a gap");
        assertEquals(0, s.phaseAt(4, LEVEL), "the dropped phase is 0 even before the preview is used");
        s.resolve(4, true);
        assertEquals(2, s.phaseAt(4, LEVEL));
        // A decision in another level: phase dropped.
        decideAndUse(s, 5, OTHER, 2);
        assertEquals(0, s.stepsAt(5));
        assertEquals(0, s.phaseAt(5, LEVEL), "phase is reported only for the level it belongs to");
    }

    @Test
    void ordinaryDecisionDropsThePhase() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 1);
        decideAndUse(s, 1, LEVEL, 1);
        assertEquals(2, s.phaseAt(1, LEVEL));
        s.decide(2, LEVEL, 0, 0);
        assertEquals(1, s.stepsAt(2));
        assertEquals(0, s.phaseAt(2, LEVEL));
        decideAndUse(s, 3, LEVEL, 1);
        assertEquals(0, s.stepsAt(3));
        assertEquals(1, s.phaseAt(3, LEVEL));
    }

    @Test
    void holdKeepsThePhaseWhileCoveredAndGivesOneStep() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 1);
        decideAndUse(s, 1, LEVEL, 1);
        decideAndUse(s, 2, LEVEL, 1); // phase 3
        for (int t = 3; t < 13; t++) {
            assertTrue(s.hold(t, LEVEL, true, 0));
            assertEquals(1, s.stepsAt(t));
            assertEquals(3, s.phaseAt(t, LEVEL));
        }
        decideAndUse(s, 13, LEVEL, 1);
        assertEquals(1, s.stepsAt(13), "the held phase 3 completes a step");
        assertEquals(0, s.phaseAt(13, LEVEL));
    }

    @Test
    void holdWhileUncoveredDropsThePhase() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 1);
        decideAndUse(s, 1, LEVEL, 1); // phase 2
        s.hold(2, LEVEL, true, 0);
        assertEquals(2, s.phaseAt(2, LEVEL));
        s.hold(3, LEVEL, false, 0); // left every field while frozen
        assertEquals(0, s.phaseAt(3, LEVEL));
        s.hold(4, LEVEL, true, 0); // back inside, still frozen
        assertEquals(0, s.phaseAt(4, LEVEL));
        decideAndUse(s, 5, LEVEL, 1);
        assertEquals(0, s.stepsAt(5), "restarts from phase 0 after unfreezing");
        assertEquals(1, s.phaseAt(5, LEVEL));
    }

    @Test
    void holdAfterAGapDropsThePhase() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 3);
        s.hold(2, LEVEL, true, 0);
        assertEquals(0, s.phaseAt(2, LEVEL));
    }

    @Test
    void clearPhase() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 2);
        s.clearPhase();
        assertEquals(0, s.phaseAt(0, LEVEL));
        s.decide(1, LEVEL, 2, 0);
        assertEquals(0, s.stepsAt(1));
    }

    @Test
    void snapshotTickCountIsRecordedWithEachDecision() {
        PlayerStepState s = new PlayerStepState();
        s.decide(0, LEVEL, 16, 101);
        assertEquals(101, s.snapshotTickCount());
        assertFalse(s.decide(0, LEVEL, 16, 200), "a second decision in the same tick is ignored");
        assertEquals(101, s.snapshotTickCount());
        s.hold(1, LEVEL, true, 105);
        assertEquals(105, s.snapshotTickCount());
        s.decide(2, LEVEL, 0, 106);
        assertEquals(106, s.snapshotTickCount());
    }

    @Test
    void levelPathMark() {
        PlayerStepState s = new PlayerStepState();
        s.markLevelPath(7);
        assertTrue(s.levelPathRan(7));
        assertFalse(s.levelPathRan(8));
    }

    @Test
    void coveredOnlyForTheTickOfACoveredDecision() {
        PlayerStepState s = new PlayerStepState();
        assertFalse(s.coveredAt(1), "no decision");
        s.decide(1, LEVEL, 16, 0);
        assertTrue(s.coveredAt(1), "covered preview");
        s.resolve(1, false);
        assertTrue(s.coveredAt(1), "covered at the snapshot, made ordinary at first use");
        assertFalse(s.coveredAt(2), "another tick");
        s.decide(2, LEVEL, 0, 0);
        assertFalse(s.coveredAt(2), "ordinary decision");
        s.hold(3, LEVEL, true, 0);
        assertTrue(s.coveredAt(3), "hold while covered");
        s.hold(4, LEVEL, false, 0);
        assertFalse(s.coveredAt(4), "hold while uncovered");
        s.decide(4, LEVEL, 16, 0); // ignored: tick 4 already has a decision
        assertFalse(s.coveredAt(4), "second decision for a tick is ignored");
    }

    @Test
    void negativeRateIsRejectedWithoutChange() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, 0, LEVEL, 16);
        assertThrows(IllegalArgumentException.class, () -> s.decide(1, LEVEL, -1, 0));
        assertEquals(1, s.stepsAt(1));
        assertEquals(4, s.stepsAt(0));
    }

    @Test
    void tickCounterWrapsAround() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, Integer.MAX_VALUE, LEVEL, 2);
        decideAndUse(s, Integer.MAX_VALUE + 1, LEVEL, 2); // Integer.MIN_VALUE after overflow: phase carried
        assertEquals(1, s.stepsAt(Integer.MIN_VALUE));
    }
}
