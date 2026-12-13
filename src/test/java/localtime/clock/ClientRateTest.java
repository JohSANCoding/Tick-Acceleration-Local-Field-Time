package localtime.clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClientRateTest {
    @AfterEach
    void normal() {
        ClientRate.reset();
    }

    /** Rule C1: one client tick per local step, so 20 * rate / 4 client ticks a second. */
    @Test
    void tickLengthForEachPreset() {
        assertEquals(200.0F, ClientRate.tickMillis(50.0F, 1), "1/4x: 5 ticks a second");
        assertEquals(100.0F, ClientRate.tickMillis(50.0F, 2), "1/2x");
        assertEquals(50.0F, ClientRate.tickMillis(50.0F, 4), "normal: vanilla");
        assertEquals(25.0F, ClientRate.tickMillis(50.0F, 8), "2x");
        assertEquals(12.5F, ClientRate.tickMillis(50.0F, 16), "4x: 80 ticks a second");
        assertEquals(6.25F, ClientRate.tickMillis(50.0F, 32), "8x: 160 ticks a second");
        assertEquals(400.0F, ClientRate.tickMillis(100.0F, 1), "a slow /tick rate is the base");
        assertEquals(50.0F, ClientRate.tickMillis(50.0F, ClientRate.quarters()), "no field: vanilla");
    }

    /** Rule C3: vanilla's 3 steps last 150 ms at every client rate. */
    @Test
    void interpolationOfThreeStepsAtEachPreset() {
        int[] rates = {1, 2, 4, 8, 16, 32};
        int[] expected = {1, 2, 3, 6, 12, 24};
        for (int i = 0; i < rates.length; i++) {
            assertEquals(expected[i], ClientRate.lerpSteps(3, rates[i]), "3 steps at " + rates[i]);
        }
    }

    @Test
    void interpolationNeverBelowOneAndRounded() {
        for (int steps = 1; steps <= 10; steps++) {
            for (int rate : new int[] {1, 2, 3, 4, 5, 8, 16, 32, 2048}) {
                int scaled = ClientRate.lerpSteps(steps, rate);
                assertTrue(scaled >= 1, steps + " at " + rate);
                assertTrue(Math.abs(scaled - steps * rate / 4.0) <= 0.5 || scaled == 1, steps + " at " + rate);
            }
            assertEquals(steps, ClientRate.lerpSteps(steps, 4), "unchanged at normal speed");
        }
        assertEquals(0, ClientRate.lerpSteps(0, 16), "no interpolation stays none");
        assertEquals(1, ClientRate.lerpSteps(1, 1));
        assertEquals(1, ClientRate.lerpSteps(2, 1), "0.5 rounds up");
    }

    /**
     * Rule C3 per entity (review point 3): for every pair of preset rates, vanilla's final 3 steps are consumed over
     * about vanilla's 150 ms. An entity's tick is called {@code 5 * min(entityRate, clientRate)} times a second; the
     * scaled steps at that frequency stay within one call of 150 ms.
     */
    @Test
    void interpolationFollowsTheEntitysCallFrequencyForEveryPair() {
        int[] rates = {1, 2, 4, 8, 16, 32};
        for (int entity : rates) {
            for (int client : rates) {
                int callRate = ClientRate.lerpCallRate(entity, client);
                double callsPerSecond = 5.0 * callRate;
                int steps = ClientRate.lerpSteps(3, callRate);
                double seconds = steps / callsPerSecond;
                assertTrue(Math.abs(seconds - 0.150) <= 1.0 / callsPerSecond + 1e-9,
                        "entity " + entity + ", client " + client + ": " + steps + " steps at " + callsPerSecond
                                + " calls a second = " + seconds + " s");
            }
        }
    }

    @Test
    void theReviewExampleAndTheHolder() {
        assertEquals(4, ClientRate.lerpCallRate(4, 32), "outside at 4, client at 8x: called 20 times a second");
        assertEquals(3, ClientRate.lerpSteps(3, ClientRate.lerpCallRate(4, 32)), "3 steps, not 24");
        assertEquals(24, ClientRate.lerpSteps(3, ClientRate.lerpCallRate(32, 32)), "never governed at 8x: 24");
        assertEquals(1, ClientRate.lerpCallRate(32, 1), "a fast mob seen from 1/4x is called once per client tick");
        try {
            ClientRate.set(32);
            assertEquals(24, ClientRate.lerpStepsFor(new Object(), 3), "no rule registered: the client's rate");
            ClientRate.setCallRateRule(entity -> ClientRate.lerpCallRate(4, ClientRate.quarters()));
            assertEquals(3, ClientRate.lerpStepsFor(new Object(), 3), "the registered rule decides");
        } finally {
            ClientRate.setCallRateRule(null);
        }
    }

    @Test
    void rateFollowsTheServersEligibility() {
        assertEquals(16, ClientRate.decide(true, 16));
        assertEquals(1, ClientRate.decide(true, 1));
        assertEquals(4, ClientRate.decide(true, 0), "no covering field");
        assertEquals(4, ClientRate.decide(false, 16), "not eligible");
    }

    @Test
    void holderDefaultsAndResets() {
        assertEquals(4, ClientRate.quarters());
        ClientRate.set(32);
        assertEquals(32, ClientRate.quarters());
        ClientRate.reset();
        assertEquals(4, ClientRate.quarters());
        assertThrows(IllegalArgumentException.class, () -> ClientRate.set(0));
        assertEquals(4, ClientRate.quarters());
    }
}
