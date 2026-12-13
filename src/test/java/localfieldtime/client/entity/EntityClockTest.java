package localfieldtime.client.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import localfieldtime.rate.StepClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EntityClockTest {
    private static final double EPS = 1e-6;
    /** Frames sampled per client tick: pt = 0, 1/F, ..., 1. */
    private static final int F = 10;

    // ---- clock ----

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 8, 16, 32})
    void stepCountsMatchTheServerClock(int rate) {
        EntityClock clock = new EntityClock();
        StepClock server = new StepClock();
        int total = 0;
        for (int tick = 0; tick < 1000; tick++) {
            int steps = clock.advance(rate);
            assertEquals(server.advance(rate), steps, "tick " + tick);
            assertEquals(server.phase(), clock.phase(), "tick " + tick);
            total += steps;
            if (tick == 79) {
                assertEquals(80 * rate / 4, total, "steps in 80 ticks");
            }
        }
        assertEquals(1000 * rate / 4, total);
    }

    @Test
    void slowRatesStartAtPhaseZeroAndWait() {
        EntityClock quarter = new EntityClock();
        int[] expected = {0, 0, 0, 1, 0, 0, 0, 1};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], quarter.advance(1), "1/4x tick " + i);
        }
        EntityClock half = new EntityClock();
        assertEquals(0, half.advance(2));
        assertEquals(1, half.advance(2));
    }

    @Test
    void phaseIsKeptAcrossARateChange() {
        EntityClock clock = new EntityClock();
        clock.advance(1);
        clock.advance(1);
        clock.advance(1);
        assertEquals(3, clock.phase());
        assertEquals(1, clock.advance(2), "3 + 2 = 5: one step");
        assertEquals(1, clock.phase());
        assertEquals(2, clock.advance(8), "1 + 8 = 9: two steps");
        assertEquals(1, clock.phase());
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 8})
    void repeatedTicksOnlyForSelfMovingRootsWithoutPassengers(int n) {
        EntityClock.Mover[] selfMoving = {EntityClock.Mover.PROJECTILE, EntityClock.Mover.ITEM,
            EntityClock.Mover.EXPERIENCE_ORB, EntityClock.Mover.FALLING_BLOCK, EntityClock.Mover.PRIMED_TNT};
        for (EntityClock.Mover mover : selfMoving) {
            assertTrue(mover.selfMoving(), mover.name());
            assertEquals(n, EntityClock.calls(n, mover, false), mover + " alone");
            assertEquals(1, EntityClock.calls(n, mover, true), mover + " with a passenger");
        }
        for (EntityClock.Mover mover : new EntityClock.Mover[] {
            EntityClock.Mover.LIVING, EntityClock.Mover.VEHICLE, EntityClock.Mover.OTHER}) {
            assertFalse(mover.selfMoving(), mover.name());
            assertEquals(1, EntityClock.calls(n, mover, false), mover + " alone");
            assertEquals(1, EntityClock.calls(n, mover, true), mover + " with a passenger");
        }
        assertEquals(EntityClock.Mover.values().length, selfMoving.length + 3, "every kind checked");
    }

    @Test
    void zeroAndOneStepTicksAreUnchangedForEveryKind() {
        for (EntityClock.Mover mover : EntityClock.Mover.values()) {
            for (boolean passengers : new boolean[] {false, true}) {
                assertEquals(0, EntityClock.calls(0, mover, passengers), mover + " waits");
                assertEquals(1, EntityClock.calls(1, mover, passengers), mover + " one step");
            }
        }
    }

    // ---- table ----

    @Test
    void tableKeepsThePhaseWhileGovernedAndDropsItWhenNot() {
        EntityClockTable<Object> table = new EntityClockTable<>();
        Object entity = new Object();
        table.beginTick();
        EntityClock first = table.govern(entity);
        first.advance(1);
        table.beginTick();
        EntityClock second = table.govern(entity);
        assertSame(first, second);
        second.advance(2);
        assertEquals(3, second.phase());

        table.beginTick();
        table.release(entity);
        assertEquals(null, table.get(entity));
        table.beginTick();
        EntityClock again = table.govern(entity);
        assertEquals(0, again.phase(), "a new clock starts at phase 0");
    }

    @Test
    void tableDropsClocksNotGovernedInThePreviousTick() {
        EntityClockTable<Object> table = new EntityClockTable<>();
        Object kept = new Object();
        Object gone = new Object();
        table.beginTick();
        table.govern(kept);
        table.govern(gone);
        table.beginTick();
        table.govern(kept);
        assertEquals(2, table.size(), "not yet dropped during the tick in which it was not visited");
        table.beginTick();
        assertEquals(1, table.size());
        assertEquals(null, table.get(gone));
        table.clear();
        assertTrue(table.isEmpty());
    }

    @Test
    void tableUsesIdentityNotEquality() {
        EntityClockTable<String> table = new EntityClockTable<>();
        String a = new String("same");
        String b = new String("same");
        table.beginTick();
        table.govern(a).advance(1);
        assertEquals(0, table.govern(b).phase());
        assertEquals(2, table.size());
    }

    // ---- drawing: lead mode ----

    /** A projectile on a straight path at 1 block per step: samples of the drawn coordinate, every frame. */
    private static List<double[]> simulateLead(int rate, int ticks, double wallAt) {
        EntityClock clock = new EntityClock();
        double v = 1.0;
        // Before entry vanilla ticked it at 1x: old = -1, pos = 0, the last frame drew pos.
        double old = -1.0;
        double pos = 0.0;
        List<double[]> samples = new ArrayList<>(); // {tick, pt, drawn, partial, steps, pos}
        for (int tick = 0; tick < ticks; tick++) {
            int steps = EntityClock.calls(clock.advance(rate), EntityClock.Mover.PROJECTILE, false);
            if (steps > 0) {
                double before = pos;
                for (int i = 0; i < steps; i++) {
                    pos = Math.min(wallAt, pos + v);
                }
                old = before;
            }
            clock.classify(true, false, v, 0.0, 0.0);
            if (clock.needsClip() && pos + v > wallAt) {
                clock.limitLead(pos, 0, 0, wallAt, 0, 0);
            }
            for (int k = 0; k <= F; k++) {
                float pt = (float) k / F;
                float partial = clock.partialTick(pt);
                double drawn = old + partial * (pos - old) + v * clock.shiftFraction(pt);
                // what the renderer gets: entity position minus shifted camera, camera at 0
                assertEquals(drawn - 0.0, old + partial * (pos - old) - clock.cameraX(0.0, pt), EPS);
                samples.add(new double[] {tick, pt, drawn, partial, steps, pos});
            }
        }
        return samples;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void leadIsContinuousMonotonicAndArrivesWithTheStep(int rate) {
        List<double[]> samples = simulateLead(rate, 40, Double.MAX_VALUE);
        assertEquals(0.0, samples.get(0)[2], EPS, "starts where the entity was on entry");
        double maxPerFrame = rate / 4.0 / F + EPS;
        for (int i = 1; i < samples.size(); i++) {
            double[] a = samples.get(i - 1);
            double[] b = samples.get(i);
            double d = b[2] - a[2];
            assertTrue(d >= -EPS, "monotonic at sample " + i);
            boolean sameInstant = a[1] == 1.0 && b[1] == 0.0;
            assertTrue(sameInstant ? Math.abs(d) <= EPS : d <= maxPerFrame,
                    "continuous at sample " + i + ": " + a[2] + " -> " + b[2]);
        }
        int stepTicks = 0;
        for (double[] s : samples) {
            if (s[4] > 0 && s[1] == 1.0) {
                assertEquals(s[5], s[2], EPS, "at the end of a step tick it is drawn at the step's end");
                stepTicks++;
            }
            if (s[4] == 0) {
                assertEquals(1.0F, (float) s[3], "partial 1 while waiting");
            }
        }
        assertEquals(40 * rate / 4, stepTicks);
    }

    @Test
    void leadStopsAtTheFirstBlockOnTheNextStep() {
        // Wall 0.4 blocks ahead of the entry position: the drawn point never passes it.
        List<double[]> samples = simulateLead(1, 12, 0.4);
        for (double[] s : samples) {
            assertTrue(s[2] <= 0.4 + EPS, "drawn at " + s[2]);
        }
        assertEquals(0.4, samples.get(2 * (F + 1) + F)[2], EPS, "waits at the wall in the third tick");
    }

    @Test
    void stuckOrStillProjectileIsHeldThenInterpolated() {
        EntityClock clock = new EntityClock();
        clock.advance(1);
        clock.classify(true, true, 1.0, 0.0, 0.0);
        assertEquals(EntityClock.Kind.STILL, clock.kind());
        assertFalse(clock.needsClip());
        assertEquals(1.0F, clock.partialTick(0.3F));
        assertEquals(0.0, clock.shiftFraction(0.3F));
        clock.classify(true, false, 0.0, 0.0, 0.0);
        assertEquals(EntityClock.Kind.STILL, clock.kind(), "zero velocity");
        clock.advance(1);
        clock.advance(1);
        assertEquals(1, clock.advance(1));
        assertEquals(0.75F + 0.25F * 0.5F, clock.partialTick(0.5F), 1e-6F, "step tick: g");
    }

    // ---- drawing: lag mode ----

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void lagHoldsUntilTheFirstStepThenSpreadsEachStep(int rate) {
        EntityClock clock = new EntityClock();
        double old = -1.0;
        double pos = 0.0;
        boolean stepped = false;
        double last = Double.NaN;
        int reachedOne = 0;
        int ticksPerStep = 4 / rate;
        int sinceStep = 0;
        for (int tick = 0; tick < 40; tick++) {
            int steps = clock.advance(rate);
            if (steps > 0) {
                old = pos;
                pos += 1.0;
                stepped = true;
                sinceStep = 0;
            } else {
                sinceStep++;
            }
            clock.classify(false, false, 0.3, 0.0, 0.0);
            assertEquals(EntityClock.Kind.LAG, clock.kind());
            assertFalse(clock.needsClip());
            for (int k = 0; k <= F; k++) {
                float pt = (float) k / F;
                float partial = clock.partialTick(pt);
                assertEquals(0.0, clock.shiftFraction(pt));
                double drawn = old + partial * (pos - old);
                if (!stepped) {
                    assertEquals(1.0F, partial, "holds before the first step");
                    assertEquals(0.0, drawn, EPS);
                } else {
                    float expected = (sinceStep + pt) / ticksPerStep;
                    assertEquals(Math.min(1.0F, expected), partial, 1e-6F, "tick " + tick + " pt " + pt);
                }
                if (!Double.isNaN(last)) {
                    double d = drawn - last;
                    assertTrue(d >= -EPS, "never backwards");
                    if (k == 0) {
                        assertEquals(last, drawn, EPS, "no jump at a tick boundary, tick " + tick);
                    } else {
                        assertTrue(d <= rate / 4.0 / F + EPS);
                    }
                }
                if (stepped && k == 0 && steps > 0) {
                    assertEquals(0.0F, partial, "runs from 0 on the step tick");
                }
                if (stepped && k == F && sinceStep == ticksPerStep - 1) {
                    assertEquals(1.0F, partial, "reaches 1 when the next step is due");
                }
                last = drawn;
                if (stepped && k == F && sinceStep == ticksPerStep - 1) {
                    reachedOne++;
                }
            }
        }
        assertEquals(40 / ticksPerStep - 1, reachedOne, "every interval but the last (cut off) reached 1");
    }

    // ---- drawing: rate changes ----

    /**
     * A self-moving entity on a straight path at 1 block per step, through a sequence of rates (quarters per tick),
     * drawn as a projectile (lead) or not (lag). Rows per tick: drawn coordinate at pt = 0, 1/F, ..., 1; plus, per
     * tick, its rate and its position after the tick. As in the game: a tick with no call leaves the old position and
     * the position alone; a tick with calls sets the old position to the position before the first call.
     */
    private static double[][] simulateRates(int[] rates, boolean projectile, double[] posAfter) {
        EntityClock clock = new EntityClock();
        EntityClock.Mover mover = projectile ? EntityClock.Mover.PROJECTILE : EntityClock.Mover.ITEM;
        double v = 1.0;
        double old = -1.0;
        double pos = 0.0;
        double[][] drawn = new double[rates.length][F + 1];
        for (int tick = 0; tick < rates.length; tick++) {
            int calls = EntityClock.calls(clock.advance(rates[tick]), mover, false);
            if (calls > 0) {
                old = pos;
                pos += calls * v;
            }
            clock.classify(projectile, false, v, 0.0, 0.0);
            for (int k = 0; k <= F; k++) {
                float pt = (float) k / F;
                drawn[tick][k] = old + clock.partialTick(pt) * (pos - old) + v * clock.shiftFraction(pt);
            }
            posAfter[tick] = pos;
        }
        return drawn;
    }

    private static int[] rates(int first, int slow, int count) {
        int[] rates = new int[count + 1];
        rates[0] = first;
        Arrays.fill(rates, 1, rates.length, slow);
        return rates;
    }

    /**
     * Into a slow rate from a fast or normal one: the drawn progress never goes backwards (so movement already shown
     * is never shown again), stays within the movement simulated so far plus, for a lead, the next step, moves at most
     * {@code rate / 4} of a step per tick while slow, and, in lag mode, is at the entity's position at the end of
     * every slow tick whose next tick steps.
     */
    @ParameterizedTest
    @ValueSource(strings = {"32,1", "16,1", "8,2", "4,1", "6,1", "5,2", "7,1", "32,2"})
    void noReplayWhenARateDropsToSlow(String spec) {
        String[] parts = spec.split(",");
        int[] rates = rates(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), 12);
        for (boolean projectile : new boolean[] {false, true}) {
            String what = (projectile ? "lead " : "lag ") + spec;
            double[] posAfter = new double[rates.length];
            double[][] drawn = simulateRates(rates, projectile, posAfter);
            double max = drawn[0][0];
            for (int tick = 0; tick < rates.length; tick++) {
                boolean slow = DrawRule.slow(rates[tick]);
                for (int k = 0; k <= F; k++) {
                    double d = drawn[tick][k];
                    String at = what + " tick " + tick + " pt " + k + ": " + d + " after " + max;
                    assertTrue(d >= max - EPS, "never backwards, never replayed: " + at);
                    assertTrue(d <= posAfter[tick] + (projectile ? 1.0 : 0.0) + EPS, "not past the motion: " + at);
                    if (slow && k > 0) {
                        assertTrue(d - drawn[tick][k - 1] <= rates[tick] / 4.0 / F + EPS, "slow pace: " + at);
                    }
                    max = Math.max(max, d);
                }
            }
            if (projectile) {
                continue;
            }
            // Lag: every slow interval, held or spread, has reached the position when the next step is due.
            int phase = StepClock.nextPhase(StepClock.nextPhase(0, rates[0]), rates[1]);
            for (int tick = 1; tick + 1 < rates.length; tick++) {
                if (StepClock.steps(phase, rates[tick + 1]) > 0) {
                    assertEquals(posAfter[tick], drawn[tick][F], EPS,
                            what + ": at the position when the next step is due, tick " + tick);
                }
                phase = StepClock.nextPhase(phase, rates[tick + 1]);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"32,1", "16,1", "4,1", "32,2", "8,2"})
    void fromAWholeStepPhaseTheDrawingIsContinuous(String spec) {
        String[] parts = spec.split(",");
        int[] rates = rates(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), 12);
        for (boolean projectile : new boolean[] {false, true}) {
            double[][] drawn = simulateRates(rates, projectile, new double[rates.length]);
            for (int tick = 1; tick < rates.length; tick++) {
                assertEquals(drawn[tick - 1][F], drawn[tick][0], EPS,
                        (projectile ? "lead " : "lag ") + spec + ": no jump into tick " + tick);
            }
        }
    }

    @Test
    void lagHoldsAfterAFastTickUntilTheFirstSlowStep() {
        EntityClock clock = new EntityClock();
        clock.advance(1);
        clock.advance(1);
        clock.advance(1);
        assertEquals(1, clock.advance(1), "a slow step");
        assertTrue(clock.slowStepTaken());
        assertEquals(8, clock.advance(32), "phase 0 kept: eight steps");
        assertFalse(clock.slowStepTaken(), "the fast tick's movement is not spread");
        clock.classify(false, false, 0.0, 0.0, 0.0);
        for (int i = 0; i < 3; i++) {
            assertEquals(0, clock.advance(1));
            assertEquals(1.0F, clock.partialTick(0.0F), "held, wait " + i);
            assertEquals(1.0F, clock.partialTick(0.5F), "held, wait " + i);
        }
        assertEquals(1, clock.advance(1));
        assertEquals(0.0F, clock.partialTick(0.0F), "the slow step is spread from its start");
        assertEquals(0.125F, clock.partialTick(0.5F), 1e-6F);

        EntityClock kept = new EntityClock();
        kept.advance(6);
        assertEquals(2, kept.phase(), "phase kept from 6/4");
        kept.classify(false, false, 0.0, 0.0, 0.0);
        assertEquals(0, kept.advance(1));
        assertEquals(1.0F, kept.partialTick(0.0F), "held, not 3/4 back into the last step");
        assertEquals(1, kept.advance(1));
        assertEquals(0.0F, kept.partialTick(0.0F));
        kept.advance(4);
        assertFalse(kept.slowStepTaken(), "a normal-rate tick also ends the slow interval");
    }

    // ---- drawing: normal and fast rates ----

    @ParameterizedTest
    @ValueSource(ints = {4, 8, 16, 32})
    void drawingIsVanillaAtNormalAndFastRates(int rate) {
        for (boolean projectile : new boolean[] {false, true}) {
            EntityClock clock = new EntityClock();
            clock.advance(rate);
            clock.classify(projectile, false, 1.0, 2.0, 3.0);
            assertFalse(clock.altersDrawing());
            assertFalse(clock.needsClip());
            assertEquals(0.37F, clock.partialTick(0.37F));
            assertEquals(5.0, clock.cameraX(5.0, 0.37F));
        }
    }

    @Test
    void cameraMovesAgainstTheShift() {
        EntityClock clock = new EntityClock();
        clock.advance(1); // pBefore 0, no step
        clock.classify(true, false, 2.0, -1.0, 4.0);
        assertTrue(clock.needsClip());
        float pt = 0.5F; // g = 0.125
        assertEquals(0.125, clock.shiftFraction(pt), EPS);
        assertEquals(10.0 - 0.25, clock.cameraX(10.0, pt), EPS);
        assertEquals(10.0 + 0.125, clock.cameraY(10.0, pt), EPS);
        assertEquals(10.0 - 0.5, clock.cameraZ(10.0, pt), EPS);
        assertEquals(1.0F, clock.partialTick(pt));
    }
}
