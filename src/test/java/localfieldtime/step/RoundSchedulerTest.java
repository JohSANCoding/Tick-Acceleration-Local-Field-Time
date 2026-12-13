package localfieldtime.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import localfieldtime.AllocationProbe;
import localfieldtime.rate.StepClock;
import org.junit.jupiter.api.Test;

class RoundSchedulerTest {
    /** Records every step and every eligibility question; targets in {@code ineligible} answer false. */
    private static final class Recorder implements RoundScheduler.Stepper<String> {
        final List<String> steps = new ArrayList<>();
        final List<String> asked = new ArrayList<>();
        final Set<String> ineligible = new HashSet<>();
        Consumer<String> onStep = t -> {
        };

        @Override
        public boolean stillEligible(String target) {
            asked.add(target);
            return !ineligible.contains(target);
        }

        @Override
        public void step(String target) {
            steps.add(target);
            onStep.accept(target);
        }
    }

    @Test
    void roundsInterleaveInAddOrderForMixedStepCounts() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 4);
        g.add("B", 2);
        g.add("C", 3);
        g.add("D", 1);
        g.add("E", 5);
        // Round 2: A B C E; round 3: A C E; round 4: A E; round 5: E. (Round 1 is vanilla's, not run here; D earned
        // one step and is not kept.)
        assertEquals(10, s.runExtraRounds());
        assertEquals(List.of("A", "B", "C", "E", "A", "C", "E", "A", "E", "E"), r.steps);
        assertFalse(r.asked.contains("D"));
    }

    @Test
    void fourTimesFieldIsNeverConsecutive() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 4);
        g.add("B", 4);
        s.runExtraRounds();
        assertEquals(List.of("A", "B", "A", "B", "A", "B"), r.steps);
    }

    @Test
    void targetDroppedMidRoundTakesNoFurtherStepsAndIsNotAskedAgain() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 5);
        g.add("B", 5);
        g.add("C", 5);
        // A's third step (round 3) makes B ineligible, after B already took its round-2 step.
        r.onStep = t -> {
            if (t.equals("A") && r.steps.size() == 4) {
                r.ineligible.add("B");
            }
        };
        s.runExtraRounds();
        assertEquals(List.of("A", "B", "C", "A", "C", "A", "C", "A", "C"), r.steps);
        assertEquals(2, r.asked.stream().filter("B"::equals).count(), "B asked in round 2 and once in round 3 only");
    }

    @Test
    void targetIneligibleAtItsFirstExtraStepNeverSteps() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 3);
        g.add("B", 3);
        r.ineligible.add("A");
        assertEquals(2, s.runExtraRounds());
        assertEquals(List.of("B", "B"), r.steps);
    }

    @Test
    void targetsAddedWhileRoundsRunAreExcluded() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 3);
        List<Boolean> accepted = new ArrayList<>();
        r.onStep = t -> accepted.add(g.add("NEW-" + r.steps.size(), 8));
        s.runExtraRounds();
        assertEquals(List.of("A", "A"), r.steps);
        assertEquals(List.of(false, false), accepted);
        assertEquals(0, s.pending());
    }

    @Test
    void reEntryIsRefusedAndTheOuterRunContinues() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 3);
        g.add("B", 3);
        List<Integer> inner = new ArrayList<>();
        List<Boolean> clears = new ArrayList<>();
        r.onStep = t -> {
            inner.add(s.runExtraRounds());
            clears.add(s.clear());
            assertTrue(s.isRunning());
        };
        assertEquals(4, s.runExtraRounds());
        assertEquals(List.of("A", "B", "A", "B"), r.steps);
        assertEquals(List.of(RoundScheduler.REFUSED, RoundScheduler.REFUSED, RoundScheduler.REFUSED,
                RoundScheduler.REFUSED), inner);
        assertEquals(List.of(false, false, false, false), clears);
        assertFalse(s.isRunning());
    }

    @Test
    void addingAPhaseGroupWhileRunningIsRejected() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 2);
        r.onStep = t -> s.addGroup("late", new Recorder());
        assertThrows(IllegalStateException.class, s::runExtraRounds);
        assertFalse(s.isRunning(), "running flag reset after an exception");
    }

    @Test
    void zeroAndOneStepTargetsAreNeverRunNorAsked() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        assertFalse(g.add("ZERO", 0));
        assertFalse(g.add("ONE", 1));
        assertEquals(0, s.pending());
        assertEquals(0, s.runExtraRounds());
        assertTrue(r.steps.isEmpty());
        assertTrue(r.asked.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> g.add("NEG", -1));
        assertThrows(NullPointerException.class, () -> g.add(null, 3));
    }

    @Test
    void phaseGroupsRunInAddOrderWithinEachRound() {
        RoundScheduler s = new RoundScheduler();
        List<String> log = new ArrayList<>();
        RoundScheduler.Stepper<String> logging = new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(String target) {
                return true;
            }

            @Override
            public void step(String target) {
                log.add(target);
            }
        };
        RoundScheduler.Group<String> blocks = s.addGroup("scheduledBlocks", logging);
        RoundScheduler.Group<String> entities = s.addGroup("entities", logging);
        RoundScheduler.Group<String> blockEntities = s.addGroup("blockEntities", logging);
        entities.add("mob", 3);
        blocks.add("block", 2);
        blockEntities.add("furnace", 4);
        s.runExtraRounds();
        assertEquals(List.of("block", "mob", "furnace", "mob", "furnace", "furnace"), log);
    }

    @Test
    void stepThatThrowsForgetsEverythingAndResetsRunning() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 4);
        g.add("B", 4);
        r.onStep = t -> {
            throw new IllegalStateException("boom");
        };
        assertThrows(IllegalStateException.class, s::runExtraRounds);
        assertFalse(s.isRunning());
        assertEquals(0, s.pending());
        r.onStep = t -> {
        };
        assertEquals(0, s.runExtraRounds(), "nothing left over for the next tick");
    }

    @Test
    void clearForgetsTargetsAndASecondRunDoesNothing() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 3);
        assertTrue(s.clear());
        assertEquals(0, s.runExtraRounds());
        g.add("B", 2);
        assertEquals(1, s.runExtraRounds());
        assertEquals(0, s.runExtraRounds());
        assertEquals(List.of("B"), r.steps);
    }

    @Test
    void manyTargetsGrowStorageAndKeepOrder() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            g.add("T" + i, 3);
        }
        for (int round = 2; round <= 3; round++) {
            for (int i = 0; i < 100; i++) {
                expected.add("T" + i);
            }
        }
        assertEquals(200, s.runExtraRounds());
        assertEquals(expected, r.steps);
    }

    @Test
    void currentRoundIsTheRoundBeingRunAndNotRunningOutside() {
        RoundScheduler s = new RoundScheduler();
        assertEquals(RoundScheduler.NOT_RUNNING, s.currentRound());
        List<String> seen = new ArrayList<>();
        RoundScheduler.Stepper<String> logging = new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(String target) {
                seen.add("ask " + target + "@" + s.currentRound());
                return true;
            }

            @Override
            public void step(String target) {
                seen.add(target + "@" + s.currentRound());
            }
        };
        RoundScheduler.Group<String> a = s.addGroup("first", logging);
        RoundScheduler.Group<String> b = s.addGroup("second", logging);
        a.add("A", 3);
        b.add("B", 4);
        assertEquals(RoundScheduler.NOT_RUNNING, s.currentRound(), "adding targets starts nothing");
        assertEquals(5, s.runExtraRounds());
        assertEquals(List.of(
                "ask A@2", "A@2", "ask B@2", "B@2",
                "ask A@3", "A@3", "ask B@3", "B@3",
                "ask B@4", "B@4"), seen);
        assertEquals(RoundScheduler.NOT_RUNNING, s.currentRound());
    }

    @Test
    void currentRoundIsResetWhenAStepThrows() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 4);
        r.onStep = t -> {
            if (s.currentRound() == 3) {
                throw new IllegalStateException("boom");
            }
        };
        assertThrows(IllegalStateException.class, s::runExtraRounds);
        assertEquals(RoundScheduler.NOT_RUNNING, s.currentRound());
        assertFalse(s.isRunning());
    }

    @Test
    void refusedReEntryDoesNotChangeTheCurrentRound() {
        RoundScheduler s = new RoundScheduler();
        Recorder r = new Recorder();
        RoundScheduler.Group<String> g = s.addGroup("entities", r);
        g.add("A", 3);
        List<Integer> rounds = new ArrayList<>();
        r.onStep = t -> {
            int before = s.currentRound();
            assertEquals(RoundScheduler.REFUSED, s.runExtraRounds());
            rounds.add(before);
            rounds.add(s.currentRound());
        };
        s.runExtraRounds();
        assertEquals(List.of(2, 2, 3, 3), rounds);
    }

    /** Hot path: adding targets (within capacity) and running rounds over several groups allocates nothing. */
    @Test
    void runningRoundsDoesNotAllocate() {
        RoundScheduler s = new RoundScheduler();
        RoundScheduler.Stepper<String> noop = new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(String target) {
                return true;
            }

            @Override
            public void step(String target) {
            }
        };
        RoundScheduler.Group<String> a = s.addGroup("first", noop);
        RoundScheduler.Group<String> b = s.addGroup("second", noop);
        RoundScheduler.Group<String> c = s.addGroup("third", noop);
        String[] targets = new String[12];
        for (int i = 0; i < targets.length; i++) {
            targets[i] = "T" + i;
        }
        AllocationProbe.assertAllocatesLessThan(64 * 1024, 20_000, 200_000, () -> {
            for (int i = 0; i < targets.length; i++) {
                (i % 3 == 0 ? a : i % 3 == 1 ? b : c).add(targets[i], 2 + i % 4);
            }
            s.runExtraRounds();
            s.pending();
            s.clear();
        });
    }

    /**
     * The whole contract with the clock: over 80 outer ticks, round one (the caller's loop) plus the extra rounds give
     * 20 steps at 1/4x, 80 at 1x and 320 at 4x, and a 1/4x target is never run on a tick in which it earned 0 steps.
     */
    @Test
    void withStepClockEightyTicksGiveTwentyEightyAndThreeHundredTwenty() {
        RoundScheduler s = new RoundScheduler();
        int[] counts = new int[3];
        RoundScheduler.Group<Integer> g = s.addGroup("entities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Integer target) {
                return true;
            }

            @Override
            public void step(Integer target) {
                counts[target]++;
            }
        });
        int[] rates = {1, 4, 16};
        StepClock[] clocks = {new StepClock(), new StepClock(), new StepClock()};
        for (int tick = 0; tick < 80; tick++) {
            for (int t = 0; t < 3; t++) {
                int steps = clocks[t].advance(rates[t]);
                if (steps >= 1) {
                    counts[t]++; // round one, run by the caller in its own loop
                }
                g.add(t, steps);
            }
            s.runExtraRounds();
        }
        assertEquals(20, counts[0]);
        assertEquals(80, counts[1]);
        assertEquals(320, counts[2]);
    }
}
