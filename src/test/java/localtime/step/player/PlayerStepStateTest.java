package localtime.step.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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

    /** Unit W3c, rule R7: a commit records the seat; a refused commit and a final decision leave it as it was. */
    @Test
    void commitRecordsTheSeatAndOnlyACommitDoes() {
        Object horse = new Object();
        Object boat = new Object();
        Object player = new Object();
        PlayerStepState s = new PlayerStepState();
        s.decide(10, LEVEL, 16, 0);
        s.resolve(10, true, horse, horse);
        assertSame(horse, s.seat());
        assertSame(horse, s.seatRoot());
        assertEquals(4, s.stepsAt(10));
        s.resolve(10, true, boat, boat);
        assertSame(horse, s.seat(), "the decision is already final");

        s.decide(11, LEVEL, 16, 0);
        s.resolve(11, false, boat, boat);
        assertEquals(1, s.stepsAt(11), "refused: ordinary");
        assertSame(horse, s.seat(), "a refused commit records no seat");

        s.decide(12, LEVEL, 16, 0);
        s.resolve(12, true, null, player);
        assertNull(s.seat(), "unmounted");
        assertSame(player, s.seatRoot());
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

    // ----------------------------------------------------------------------------------------------------------------
    // Unit W3d: items run in a tick

    /**
     * Fake items: logs "L k", "P k" (a "*" marks vanilla's own call) and "pos" (reposition), and answers
     * {@code canContinue} false from the moment the log reaches {@code stopAfter} entries.
     */
    private static final class Log implements PlayerStepState.Items {
        final java.util.List<String> log = new java.util.ArrayList<>();
        int stopAfter = Integer.MAX_VALUE;

        @Override
        public boolean canContinue() {
            return log.size() < stopAfter;
        }

        @Override
        public void reposition() {
            log.add("pos");
        }

        @Override
        public void levelItem(int k) {
            log.add("L" + k);
        }

        @Override
        public void livingStep(int k, boolean vanillaCall) {
            log.add("P" + k + (vanillaCall ? "*" : ""));
        }
    }

    /**
     * One server tick as the Minecraft side drives it: the level path (its own L1, then the mark), rounds 2 and up
     * while due (the players' group's living step, then the player's level-path item from its slot among the
     * entities), then the connection path. Returns the living steps taken.
     */
    private static int tick(PlayerStepState s, int tick, Log items, boolean levelPath) {
        return tick(s, tick, items, levelPath, false);
    }

    /**
     * As {@link #tick(PlayerStepState, int, Log, boolean)}; with {@code entities}, an entity "A" ticked before the
     * player and an entity "B" after it, in every round they log "Ar" and "Br" around the player's level-path item.
     */
    private static int tick(PlayerStepState s, int tick, Log items, boolean levelPath, boolean entities) {
        int steps = s.stepsAt(tick);
        if (levelPath) {
            if (entities) {
                items.log.add("A1");
            }
            if (steps > 0) {
                items.log.add("L1");
            }
            s.markLevelPath(tick);
            if (entities) {
                items.log.add("B1");
            }
            for (int r = 2; s.livingDue(tick, r) || s.levelDue(tick, r); r++) {
                s.runLiving(tick, r, items); // the players' group, first in the round
                if (entities) {
                    items.log.add("A" + r);
                }
                s.runLevel(tick, r, items); // the player's slot in the entities' group
                if (entities) {
                    items.log.add("B" + r);
                }
            }
        }
        return steps <= 0 ? 0 : s.runConnection(tick, steps, levelPath, items);
    }

    private static PlayerStepState decided(int tick, int rate) {
        PlayerStepState s = new PlayerStepState();
        s.decide(tick, LEVEL, rate, 0);
        s.resolve(tick, true);
        return s;
    }

    @Test
    void itemsAreInterleavedInVanillasOrder() {
        int[] rates = {4, 8, 16, 32};
        String[] expected = {
            "[L1, P1*]",
            "[L1, P1, L2, P2*]",
            "[L1, P1, L2, P2, L3, P3, L4, P4*]",
            "[L1, P1, L2, P2, L3, P3, L4, P4, L5, P5, L6, P6, L7, P7, L8, P8*]"};
        for (int i = 0; i < rates.length; i++) {
            PlayerStepState s = decided(10, rates[i]);
            Log items = new Log();
            int taken = tick(s, 10, items, true);
            assertEquals(expected[i], items.log.toString(), "rate " + rates[i]);
            assertEquals(rates[i] / 4, taken);
            assertEquals(rates[i] / 4, s.livingStepsDone(10));
            assertEquals(rates[i] / 4, s.levelItemsDone(10));
            assertFalse(s.stoppedAt(10));
        }
    }

    /**
     * Review fix A: {@code L_r} runs at the player's place among the entities of round r, after {@code P_(r-1)} at the
     * start of the round: an entity ticked before the player sees the player's item of the previous step, one after it
     * sees this step's, as in vanilla's ticks.
     */
    @Test
    void levelItemsKeepThePlayersPlaceAmongTheEntities() {
        PlayerStepState s = decided(10, 16);
        Log items = new Log();
        assertEquals(4, tick(s, 10, items, true, true));
        assertEquals("[A1, L1, B1, P1, A2, L2, B2, P2, A3, L3, B3, P3, A4, L4, B4, P4*]", items.log.toString());
    }

    @Test
    void zeroStepTickRunsNothing() {
        PlayerStepState s = decided(0, 1); // 1/4x from phase 0: 0 steps
        assertEquals(0, s.stepsAt(0));
        Log items = new Log();
        assertEquals(0, tick(s, 0, items, true));
        assertEquals("[]", items.log.toString());
        assertFalse(s.livingDue(0, 2));
        assertFalse(s.levelDue(0, 2));
        assertEquals(0, s.levelItemsDone(0));
    }

    @Test
    void roundItemsAreDueOnlyInOrderAndOnlyUpToTheSteps() {
        PlayerStepState s = decided(3, 16);
        assertFalse(s.livingDue(3, 2), "the level path has not run");
        s.markLevelPath(3);
        assertFalse(s.livingDue(3, 1));
        assertFalse(s.livingDue(3, 3), "round 2 first");
        assertTrue(s.livingDue(3, 2));
        assertFalse(s.levelDue(3, 2), "P1 before L2");
        assertFalse(s.livingDue(4, 2), "another tick");
        Log items = new Log();
        assertFalse(s.runLevel(3, 2, items), "L2 is not due before P1");
        assertTrue(s.runLiving(3, 2, items));
        assertFalse(s.runLiving(3, 2, items), "P1 runs once");
        assertFalse(s.livingDue(3, 3), "L2 before P2");
        assertTrue(s.levelDue(3, 2));
        assertTrue(s.runLevel(3, 2, items));
        assertFalse(s.runLevel(3, 2, items), "L2 runs once");
        assertTrue(s.runLiving(3, 3, items));
        assertTrue(s.runLevel(3, 3, items));
        assertTrue(s.runLiving(3, 4, items));
        assertTrue(s.runLevel(3, 4, items));
        assertFalse(s.livingDue(3, 5), "4 steps: no round 5");
        assertFalse(s.levelDue(3, 5));
        assertEquals("[P1, L2, P2, L3, P3, L4]", items.log.toString());
    }

    /** The player's slot among the entities did not run in a round: the connection path runs that L item first. */
    @Test
    void missedLevelItemRunsOnTheConnectionPath() {
        PlayerStepState s = decided(5, 16);
        Log items = new Log();
        items.log.add("L1");
        s.markLevelPath(5);
        assertTrue(s.runLiving(5, 2, items));
        assertFalse(s.livingDue(5, 3), "no round 3 without L2");
        assertEquals(4, s.runConnection(5, 4, true, items));
        assertEquals("[L1, P1, L2, P2*, pos, L3, P3, pos, L4, P4]", items.log.toString());
    }

    /** A stop during an early living step in a round: nothing more runs, not even vanilla's own call. */
    @Test
    void stopAfterAnEarlyLivingStep() {
        PlayerStepState s = decided(20, 32);
        Log items = new Log();
        items.stopAfter = 4; // L1, P1, L2, P2: the player died in P2
        assertEquals(2, tick(s, 20, items, true));
        assertEquals("[L1, P1, L2, P2]", items.log.toString());
        assertTrue(s.stoppedAt(20));
        assertFalse(s.levelDue(20, 3));
        assertFalse(s.livingDue(20, 4));
        assertFalse(s.levelPathRepeats(19));
        assertTrue(s.levelPathRepeats(20), "a later level path in the same tick would be a second one");
    }

    /** A stop before any living step (dead after its level path): vanilla's own call still runs, once. */
    @Test
    void stopBeforeAnyLivingStepKeepsVanillasCall() {
        PlayerStepState s = decided(20, 16);
        Log items = new Log();
        items.stopAfter = 1; // after L1
        assertEquals(1, tick(s, 20, items, true));
        assertEquals("[L1, P1*]", items.log.toString());
        // During the level ticks (before the connection path) a later level path would not be a second one.
        PlayerStepState t = decided(21, 16);
        Log dead = new Log();
        dead.stopAfter = 0;
        t.markLevelPath(21);
        assertFalse(t.runLiving(21, 2, dead));
        assertTrue(t.stoppedAt(21));
        assertFalse(t.levelPathRepeats(21), "no living step ran in a round");
    }

    /** A stop after a round's level-path item (the mining clock left the player dying). */
    @Test
    void stopAfterALevelItem() {
        PlayerStepState s = decided(20, 16);
        Log items = new Log();
        items.stopAfter = 3; // L1, P1, L2
        assertEquals(1, tick(s, 20, items, true));
        assertEquals("[L1, P1, L2]", items.log.toString());
    }

    /** The level path did not run (out of range, cancelled): all living steps on the connection path, no L items. */
    @Test
    void fallbackWhenTheLevelPathDidNotRun() {
        PlayerStepState s = decided(30, 16);
        Log items = new Log();
        assertEquals(4, tick(s, 30, items, false));
        assertEquals("[P1*, pos, P2, pos, P3, pos, P4]", items.log.toString());
        assertEquals(0, s.levelItemsDone(30));
        // A stop on the connection path ends the steps there, as before.
        PlayerStepState t = decided(31, 16);
        Log cut = new Log();
        cut.stopAfter = 3; // P1, pos, P2: died in P2
        assertEquals(2, tick(t, 31, cut, false));
        assertEquals("[P1*, pos, P2]", cut.log.toString());
    }

    /** The level path ran but no round ran (no stepper in the level): the connection path runs the L items too. */
    @Test
    void levelPathWithoutRoundsRunsTheRestOnTheConnectionPath() {
        PlayerStepState s = decided(40, 16);
        Log items = new Log();
        items.log.add("L1");
        s.markLevelPath(40);
        assertEquals(4, s.runConnection(40, 4, true, items));
        assertEquals("[L1, P1*, pos, L2, P2, pos, L3, P3, pos, L4, P4]", items.log.toString());
    }

    /** Rounds cut short without a stop (rounds abandoned): the connection path continues in order. */
    @Test
    void connectionPathContinuesAfterPartialRounds() {
        PlayerStepState s = decided(50, 32);
        Log items = new Log();
        items.log.add("L1");
        s.markLevelPath(50);
        s.runLiving(50, 2, items);
        s.runLevel(50, 2, items);
        s.runLiving(50, 3, items);
        s.runLevel(50, 3, items);
        assertEquals(8, s.runConnection(50, 8, true, items));
        assertEquals("[L1, P1, L2, P2, L3, P3*, pos, L4, P4, pos, L5, P5, pos, L6, P6, pos, L7, P7, pos, L8, P8]",
                items.log.toString());
    }

    @Test
    void progressBelongsToItsTick() {
        PlayerStepState s = decided(60, 16);
        Log items = new Log();
        tick(s, 60, items, true);
        assertEquals(4, s.livingStepsDone(60));
        assertEquals(0, s.livingStepsDone(61));
        assertEquals(0, s.levelItemsDone(61));
        assertFalse(s.stoppedAt(61));
        s.decide(61, LEVEL, 16, 0);
        s.resolve(61, true);
        s.markLevelPath(61);
        assertEquals(1, s.levelItemsDone(61));
        assertEquals(0, s.livingStepsDone(61));
    }

    @Test
    void tickCounterWrapsAround() {
        PlayerStepState s = new PlayerStepState();
        decideAndUse(s, Integer.MAX_VALUE, LEVEL, 2);
        decideAndUse(s, Integer.MAX_VALUE + 1, LEVEL, 2); // Integer.MIN_VALUE after overflow: phase carried
        assertEquals(1, s.stepsAt(Integer.MIN_VALUE));
    }
}
