package localtime.client.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Unit W3b, rule C2: the entity clocks and drawing relative to the client's rate. */
class RelativeEntityClockTest {
    private static final double EPS = 1e-6;
    private static final int F = 10;
    /** Entity rates: the presets and 4 (outside every field). */
    private static final int[] RATES = {1, 2, 4, 8, 16, 32};

    @Test
    void everyPairOfEntityAndClientRateAveragesToTheRatio() {
        for (int entity : RATES) {
            for (int client : RATES) {
                EntityClock clock = new EntityClock();
                int total = 0;
                for (int tick = 0; tick < client; tick++) {
                    int steps = clock.advance(entity, client);
                    assertTrue(clock.phase() >= 0 && clock.phase() < client);
                    total += steps;
                }
                assertEquals(entity, total, "entity " + entity + " against client " + client + " over " + client
                        + " client ticks");
                assertEquals(0, clock.phase(), "a full cycle ends at phase 0");
                assertEquals(DrawRule.slow(entity, client), entity < client);
            }
        }
    }

    @Test
    void outsideEveryFieldWhileTheClientIsFast() {
        // An entity outside every field (4) seen from a 4x field (16): one step every fourth client tick.
        EntityClock clock = new EntityClock();
        int[] expected = {0, 0, 0, 1, 0, 0, 0, 1};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], clock.advance(4, 16), "tick " + i);
        }
        assertTrue(clock.altersDrawing(), "drawn slow");
        // ... and from a 1/4x field (1): four steps per client tick, drawn as vanilla.
        EntityClock fast = new EntityClock();
        assertEquals(4, fast.advance(4, 1));
        assertEquals(4, EntityClock.calls(4, EntityClock.Mover.PROJECTILE, false), "an arrow is ticked 4 times");
        assertEquals(1, EntityClock.calls(4, EntityClock.Mover.LIVING, false), "a mob once");
        assertFalse(fast.altersDrawing());
    }

    @Test
    void aChangeOfClientRateConvertsThePhase() {
        EntityClock clock = new EntityClock();
        clock.advance(4, 16);
        clock.advance(4, 16);
        clock.advance(4, 16);
        assertEquals(12, clock.phase());
        assertEquals(0, clock.advance(4, 32), "converted to 24: 24 + 4 < 32");
        assertEquals(28, clock.phase());
        assertEquals(32, clock.base());
        assertFalse(clock.slowStepTaken(), "lag drawing holds until the next slow step");
        assertEquals(1, clock.advance(4, 32), "28 + 4 = 32: the step falls where it would have at 16");
        assertEquals(0, clock.phase());
        assertTrue(clock.slowStepTaken());
        clock.advance(1, 4);
        clock.advance(1, 4);
        clock.advance(1, 4);
        assertEquals(3, clock.phase());
        assertEquals(1, clock.advance(4, 16), "converted to 12: 12 + 4 = 16");
        assertEquals(0, clock.phase());
        clock.advance(4, 16);
        assertEquals(4, clock.phase(), "same client rate: phase kept");
        assertEquals(2, clock.advance(8, 4), "converted to 1: 1 + 8 against 4");
        assertEquals(1, clock.phase());
    }

    /**
     * Review point 3 of W3b round 1: three client ticks at 4/16 put an outside arrow 0.75 of a step ahead; when the
     * client goes to 4/32 the drawing continues from there instead of starting at zero again. Also further increases
     * of the client's rate between presets (exact conversions), for lead and lag drawing.
     */
    @ParameterizedTest
    @ValueSource(strings = {"4:16,16,16,32", "4:16,32", "4:4,16", "4:8,32", "1:2,8", "2:4,32", "4:16,16,16,16,32",
        "1:4,4,4,16", "4:8,8,8,16,32"})
    void aRisingClientRateNeverDrawsBackwards(String spec) {
        String[] parts = spec.split(":");
        int rate = Integer.parseInt(parts[0]);
        String[] seq = parts[1].split(",");
        // each listed client rate for one tick, the last one for 12 more
        int[] clients = new int[seq.length + 12];
        for (int i = 0; i < clients.length; i++) {
            clients[i] = Integer.parseInt(seq[Math.min(i, seq.length - 1)]);
        }
        int[] rates = new int[clients.length];
        java.util.Arrays.fill(rates, rate);
        for (boolean projectile : new boolean[] {false, true}) {
            double[] posAfter = new double[rates.length];
            double[][] drawn = simulate(rates, clients, projectile, posAfter);
            double max = drawn[0][0];
            for (int tick = 0; tick < rates.length; tick++) {
                for (int k = 0; k <= F; k++) {
                    double d = drawn[tick][k];
                    String at = (projectile ? "lead " : "lag ") + spec + " tick " + tick + " pt " + k + ": " + d
                            + " after " + max;
                    assertTrue(d >= max - EPS, "never backwards: " + at);
                    assertTrue(d <= posAfter[tick] + (projectile ? 1.0 : 0.0) + EPS, "not past the motion: " + at);
                    max = Math.max(max, d);
                }
            }
        }
    }

    @Test
    void theReviewExampleKeepsTheLead() {
        int[] clients = {16, 16, 16, 32};
        int[] rates = {4, 4, 4, 4};
        double[][] drawn = simulate(rates, clients, true, new double[rates.length]);
        assertEquals(0.75, drawn[2][F] - 0.0, EPS, "three ticks at 4/16: 0.75 of a step ahead of position 0");
        assertEquals(0.75, drawn[3][0], EPS, "the first tick at 4/32 starts where the last one ended");
        assertEquals(0.875, drawn[3][F], EPS, "and goes on at the new pace");
    }

    /**
     * A falling client rate converts with rounding down: lead drawing may step back by less than one tick's share of a
     * step at the new base ({@code 1 / newBase}), never more. Lag drawing never steps back. The entity stays slow
     * against the new rate: a lead-drawn projectile that stops being slow starts from its simulated position, as in
     * W6a (see {@link #neverBackwardsAtAnyClientRate}).
     */
    @ParameterizedTest
    @ValueSource(strings = {"1:16,16,16,16,16,16,16,16,16,16,16,16,16,4", "4:32,32,32,16", "2:32,32,32,8", "1:8,8,8,2",
        "4:32,32,32,32,32,32,32,8"})
    void aFallingClientRateStepsBackLessThanOneTick(String spec) {
        String[] parts = spec.split(":");
        int rate = Integer.parseInt(parts[0]);
        String[] seq = parts[1].split(",");
        int[] clients = new int[seq.length + 12];
        for (int i = 0; i < clients.length; i++) {
            clients[i] = Integer.parseInt(seq[Math.min(i, seq.length - 1)]);
        }
        int[] rates = new int[clients.length];
        java.util.Arrays.fill(rates, rate);
        for (boolean projectile : new boolean[] {false, true}) {
            double[][] drawn = simulate(rates, clients, projectile, new double[rates.length]);
            double max = drawn[0][0];
            for (int tick = 0; tick < rates.length; tick++) {
                double slack = projectile ? 1.0 / clients[tick] : 0.0;
                for (int k = 0; k <= F; k++) {
                    double d = drawn[tick][k];
                    assertTrue(d > max - slack - EPS || (!projectile && d >= max - EPS),
                            (projectile ? "lead " : "lag ") + spec + " tick " + tick + " pt " + k + ": " + d + " after "
                                    + max);
                    max = Math.max(max, d);
                }
            }
        }
    }

    @Test
    void callsAreCappedAtThirtyTwo() {
        assertEquals(32, EntityClock.MAX_CALLS);
        EntityClock clock = new EntityClock();
        assertEquals(32, clock.advance(32, 1), "8x seen from 1/4x");
        assertEquals(32, EntityClock.calls(32, EntityClock.Mover.ITEM, false));
        assertEquals(32, EntityClock.calls(2048, EntityClock.Mover.ITEM, false), "a configured 512x from 1/4x");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 4, 8, 16, 32})
    void equalRatesAlterNothing(int rate) {
        for (boolean projectile : new boolean[] {false, true}) {
            EntityClock clock = new EntityClock();
            for (int tick = 0; tick < 5; tick++) {
                assertEquals(1, clock.advance(rate, rate), "one step per client tick");
                clock.classify(projectile, false, 1.0, 2.0, 3.0);
                assertFalse(clock.altersDrawing());
                assertFalse(clock.needsClip());
                assertEquals(0.37F, clock.partialTick(0.37F));
                assertEquals(5.0, clock.cameraX(5.0, 0.37F));
            }
        }
        assertEquals(0.37F, DrawRule.lagPartial(0, rate, rate, true, 0.37F));
        assertEquals(0.37F, DrawRule.leadPartial(0, rate, rate, 1, 0.37F));
        assertEquals(0.0, DrawRule.leadShift(0, rate, rate, 0, 1.0, 0.37F));
    }

    @Test
    void drawRuleWithAnotherClientRate() {
        // Entity at 4 (outside), client at 16 (4x): a step spreads over 4 client ticks.
        assertTrue(DrawRule.slow(4, 16));
        assertFalse(DrawRule.slow(16, 16));
        assertFalse(DrawRule.slow(16, 8));
        assertEquals(0.125F, DrawRule.lagPartial(0, 4, 16, true, 0.5F));
        assertEquals(0.875F, DrawRule.lagPartial(12, 4, 16, true, 0.5F));
        assertEquals(1.0F, DrawRule.lagPartial(12, 4, 16, false, 0.5F), "held before the first slow step");
        assertEquals(1.0F, DrawRule.leadPartial(4, 4, 16, 0, 0.5F), "no step: partial 1");
        assertEquals(0.375, DrawRule.leadShift(4, 4, 16, 0, 1.0, 0.5F), 1e-9);
        assertEquals(0.875F, DrawRule.leadPartial(12, 4, 16, 1, 0.5F), "step tick: g");
        assertEquals(0.0, DrawRule.leadShift(12, 4, 16, 1, 1.0, 0.5F));
    }

    // ---- no backward movement with a client rate other than 4 ----

    /**
     * A self-moving entity on a straight path at 1 block per step through a sequence of entity rates, with the client
     * at {@code client}, drawn as a projectile (lead) or not (lag), as in {@code EntityClockTest.simulateRates}.
     */
    private static double[][] simulate(int[] rates, int client, boolean projectile, double[] posAfter) {
        int[] clients = new int[rates.length];
        java.util.Arrays.fill(clients, client);
        return simulate(rates, clients, projectile, posAfter);
    }

    /** As above with the client's rate per tick. */
    private static double[][] simulate(int[] rates, int[] clients, boolean projectile, double[] posAfter) {
        EntityClock clock = new EntityClock();
        EntityClock.Mover mover = projectile ? EntityClock.Mover.PROJECTILE : EntityClock.Mover.ITEM;
        double old = -1.0;
        double pos = 0.0;
        double[][] drawn = new double[rates.length][F + 1];
        for (int tick = 0; tick < rates.length; tick++) {
            int calls = EntityClock.calls(clock.advance(rates[tick], clients[tick]), mover, false);
            if (calls > 0) {
                old = pos;
                pos += calls;
            }
            clock.classify(projectile, false, 1.0, 0.0, 0.0);
            for (int k = 0; k <= F; k++) {
                float pt = (float) k / F;
                drawn[tick][k] = old + clock.partialTick(pt) * (pos - old) + clock.shiftFraction(pt);
            }
            posAfter[tick] = pos;
        }
        return drawn;
    }

    /**
     * Steady slow rates and drops from a fast or equal rate to a slow one (as W6a's own test at base 4). A lead-drawn
     * projectile that goes from slow to fast is not covered: as in W6a, its first fast tick starts from its simulated
     * position, up to one step behind the lead it was drawn at.
     */
    @ParameterizedTest
    @ValueSource(strings = {"16:4,4", "16:1,1", "32:4,4", "8:2,2", "8:4,4", "2:1,1", "16:32,4", "16:16,4", "32:8,2",
        "1:4,1", "8:32,8,2", "32:64,8"})
    void neverBackwardsAtAnyClientRate(String spec) {
        String[] parts = spec.split(":");
        int client = Integer.parseInt(parts[0]);
        String[] seq = parts[1].split(",");
        // first rate for one tick, then each further rate for 12 ticks
        int[] rates = new int[1 + 12 * (seq.length - 1)];
        rates[0] = Integer.parseInt(seq[0]);
        for (int s = 1; s < seq.length; s++) {
            for (int i = 0; i < 12; i++) {
                rates[1 + 12 * (s - 1) + i] = Integer.parseInt(seq[s]);
            }
        }
        for (boolean projectile : new boolean[] {false, true}) {
            String what = (projectile ? "lead " : "lag ") + spec;
            double[] posAfter = new double[rates.length];
            double[][] drawn = simulate(rates, client, projectile, posAfter);
            double max = drawn[0][0];
            for (int tick = 0; tick < rates.length; tick++) {
                boolean slow = DrawRule.slow(rates[tick], client);
                for (int k = 0; k <= F; k++) {
                    double d = drawn[tick][k];
                    String at = what + " tick " + tick + " pt " + k + ": " + d + " after " + max;
                    assertTrue(d >= max - EPS, "never backwards: " + at);
                    assertTrue(d <= posAfter[tick] + (projectile ? 1.0 : 0.0) + EPS, "not past the motion: " + at);
                    if (slow && k > 0) {
                        assertTrue(d - drawn[tick][k - 1] <= (double) rates[tick] / client / F + EPS, "slow pace: " + at);
                    }
                    max = Math.max(max, d);
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {8, 16, 32})
    void outsideEntityFromAFastClientMovesAtItsOwnPaceSmoothly(int client) {
        // Entity at 4 seen from a fast client: after the first step, the drawing is continuous across ticks.
        int[] rates = new int[40];
        java.util.Arrays.fill(rates, 4);
        for (boolean projectile : new boolean[] {false, true}) {
            double[][] drawn = simulate(rates, client, projectile, new double[rates.length]);
            int ticksPerStep = client / 4;
            for (int tick = ticksPerStep; tick < rates.length; tick++) {
                assertEquals(drawn[tick - 1][F], drawn[tick][0], EPS,
                        (projectile ? "lead" : "lag") + " at client " + client + ": no jump into tick " + tick);
            }
            // in real time: 40 client ticks at 5 * client per second, 40 * 4 / client steps = 20 steps per second
            assertEquals(40.0 * 4 / client, simulateSteps(rates, client), EPS);
        }
    }

    private static double simulateSteps(int[] rates, int client) {
        EntityClock clock = new EntityClock();
        int total = 0;
        for (int rate : rates) {
            total += clock.advance(rate, client);
        }
        return total;
    }
}
