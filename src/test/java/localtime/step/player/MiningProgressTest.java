package localtime.step.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Unit W3d, rules M1 to M5: the accumulator's arithmetic. */
class MiningProgressTest {
    /** Dirt with a stone shovel on the ground: 4 / 0.5 / 30 per step. */
    private static final float GROUND = 4.0F / 0.5F / 30.0F;
    /** The same in the air: vanilla divides the dig speed by 5 while not on the ground. */
    private static final float AIR = 4.0F / 5.0F / 0.5F / 30.0F;

    @Test
    void newAndResetAreUntrackedAndZero() {
        MiningProgress p = new MiningProgress();
        assertFalse(p.isTracked());
        assertEquals(0.0F, p.value());
        p.seed(GROUND);
        p.reset();
        assertFalse(p.isTracked());
        assertEquals(0.0F, p.value());
    }

    /** At constant speed the value is bit for bit vanilla's {@code sample * (float) (elapsed + 1)}, at every step. */
    @Test
    void constantSpeedIsExactlyVanillasProduct() {
        float[] samples = {GROUND, AIR, 1.0F / 30.0F, 0.1F, 0.7F / 3.0F, 1.0F / 3.0F, 0.013F, 1.0F / 100.0F};
        for (float s : samples) {
            MiningProgress p = new MiningProgress();
            p.seed(s);
            for (int n = 1; n <= 200; n++) {
                assertEquals(Float.floatToIntBits(s * (float) n), Float.floatToIntBits(p.value()),
                        "sample " + s + ", " + n + " steps");
                assertEquals(Float.floatToIntBits(s * (float) (n + 3)), Float.floatToIntBits(p.valueWith(s, 3)));
                p.add(s);
            }
        }
    }

    /** Three samples on the ground then four in the air: 0.8 + 0.2133, priced per step (vanilla: 7 * AIR). */
    @Test
    void speedChangeIsPricedPerStep() {
        MiningProgress p = new MiningProgress();
        p.seed(GROUND); // START
        p.add(GROUND);
        p.add(GROUND);
        assertEquals(3 * GROUND, p.value(), 1e-6F);
        for (int i = 0; i < 4; i++) {
            p.add(AIR);
        }
        assertEquals(3 * GROUND + 4 * AIR, p.value(), 1e-6F);
        assertTrue(p.value() >= MiningProgress.STOP_THRESHOLD, "accepted at STOP");
        assertTrue(p.value() >= MiningProgress.COMPLETE_THRESHOLD, "even past 1.0");
        assertFalse(AIR * 7.0F >= MiningProgress.STOP_THRESHOLD, "vanilla's whole-break price would refuse it");
        // Back to the ground speed: a third run.
        float before = p.value();
        p.add(GROUND);
        assertEquals(before + GROUND, p.value(), 1e-6F);
    }

    @Test
    void thresholds() {
        // 0.7 at STOP: dirt with a stone shovel needs 3 samples (0.8), not 2 (0.533).
        MiningProgress p = new MiningProgress();
        p.seed(GROUND);
        p.add(GROUND);
        assertFalse(p.value() >= MiningProgress.STOP_THRESHOLD);
        p.add(GROUND);
        assertTrue(p.value() >= MiningProgress.STOP_THRESHOLD);
        // 1.0 for a delayed break: 4 samples (1.0667), not 3.
        assertFalse(p.value() >= MiningProgress.COMPLETE_THRESHOLD);
        p.add(GROUND);
        assertTrue(p.value() >= MiningProgress.COMPLETE_THRESHOLD);
        // A delayed break that completes by accumulation: 2 on the ground (0.533), then the air speed.
        MiningProgress d = new MiningProgress();
        d.seed(GROUND);
        d.add(GROUND);
        int air = 0;
        while (d.value() < MiningProgress.COMPLETE_THRESHOLD) {
            d.add(AIR);
            air++;
        }
        assertEquals(9, air, "0.5333 + 9 * 0.05333 = 1.0133");
    }

    @Test
    void startFromTakesVanillasCurrentValue() {
        MiningProgress p = new MiningProgress();
        p.startFrom(AIR, 12);
        assertTrue(p.isTracked());
        assertEquals(Float.floatToIntBits(AIR * 12.0F), Float.floatToIntBits(p.value()));
        p.add(GROUND);
        assertEquals(AIR * 12.0F + GROUND, p.value(), 1e-6F);
    }

    @Test
    void valueWithDoesNotChangeTheProgress() {
        MiningProgress p = new MiningProgress();
        p.seed(GROUND);
        p.add(AIR);
        float v = p.value();
        assertEquals(v + 2 * GROUND, p.valueWith(GROUND, 2), 1e-6F);
        assertEquals(v + 3 * AIR, p.valueWith(AIR, 3), 1e-6F);
        assertEquals(v, p.valueWith(AIR, 0));
        assertEquals(v, p.value());
    }

    /** Rule M5: STOP hands the active break's progress to the delayed break; later steps add to the delayed copy. */
    @Test
    void handOverToTheDelayedBreak() {
        MiningProgress active = new MiningProgress();
        MiningProgress delayed = new MiningProgress();
        active.seed(GROUND);
        active.add(AIR);
        delayed.copyFrom(active);
        assertTrue(delayed.isTracked());
        assertEquals(active.value(), delayed.value());
        delayed.add(AIR);
        assertEquals(GROUND + 2 * AIR, delayed.value(), 1e-6F);
        assertEquals(GROUND + AIR, active.value(), 1e-6F, "the active one is not changed by the delayed one");
        MiningProgress untracked = new MiningProgress();
        delayed.copyFrom(untracked);
        assertFalse(delayed.isTracked(), "an untracked break hands over an untracked one");
    }

    /** Rule M4: the slack is one budget per tick, applied to the accumulated value at the current speed. */
    @Test
    void slackOncePerTickAcrossStops() {
        AllowanceWindow w = new AllowanceWindow();
        MiningProgress first = new MiningProgress();
        first.seed(GROUND);
        // 4x: budget 3. 0.267 needs 2 more samples to reach 0.7.
        assertEquals(2, w.takeMiningSlack(50, 4, first, GROUND));
        assertTrue(first.valueWith(GROUND, 2) >= MiningProgress.STOP_THRESHOLD);
        MiningProgress second = new MiningProgress();
        second.seed(GROUND);
        assertEquals(0, w.takeMiningSlack(50, 4, second, GROUND), "1 left is not enough");
        assertEquals(2, w.miningSlackUsed(50));
        // A break that accumulated in the air: 3 ground + 1 air = 0.853 already.
        MiningProgress third = new MiningProgress();
        third.seed(GROUND);
        third.add(GROUND);
        third.add(GROUND);
        third.add(AIR);
        assertEquals(0, w.takeMiningSlack(50, 4, third, AIR), "accepted without slack");
        // Next tick, in the air: 0.267 + k * 0.0533 >= 0.7 needs 9 > 7 at 8x: takes nothing.
        MiningProgress slow = new MiningProgress();
        slow.seed(GROUND);
        assertEquals(0, w.takeMiningSlack(51, 8, slow, AIR));
        assertEquals(0, w.miningSlackUsed(51));
        // 0.533 + k * 0.0533: needs 4 (0.7467; 3 gives 0.693).
        slow.add(GROUND);
        assertEquals(4, w.takeMiningSlack(51, 8, slow, AIR));
        assertEquals(4, w.miningSlackUsed(51));
    }

    /**
     * Review round 2 (the reviewer's sequence, 1/4x): break B is started on the ground while break A is delayed. On
     * A's three clock calls B is sampled on each (on the ground), then four calls in the air: START's sample plus 3 on
     * the ground and 4 in the air, 4 x 0.2667 + 4 x 0.0533 = 1.28, each step at its own speed. Crediting the three
     * calls later at the air speed would give 1 x 0.2667 + 7 x 0.0533 = 0.64, under 0.7.
     */
    @Test
    void everyClockCallIsSampledAtItsOwnSpeed() {
        Object dirt = new Object();
        MiningProgress b = new MiningProgress();
        b.seed(GROUND, 100, dirt); // START at gameTicks 100
        for (int t = 101; t <= 103; t++) {
            assertTrue(b.addStep(GROUND, t), "A's call " + t + ": B sampled on the ground");
        }
        assertEquals(Float.floatToIntBits(GROUND * 4.0F), Float.floatToIntBits(b.value()), "vanilla's 4 samples");
        for (int t = 104; t <= 107; t++) {
            assertTrue(b.addStep(AIR, t));
        }
        assertEquals(4 * GROUND + 4 * AIR, b.value(), 1e-6F);
        assertEquals(1.28F, b.value(), 1e-5F);
        assertTrue(b.value() >= MiningProgress.STOP_THRESHOLD, "accepted at STOP");
        assertFalse(GROUND + 7 * AIR >= MiningProgress.STOP_THRESHOLD, "the repricing it replaces would refuse it");
    }

    /** One sample per clock call: a second sample for the same call is ignored. */
    @Test
    void oneSamplePerClockCall() {
        Object dirt = new Object();
        MiningProgress p = new MiningProgress();
        p.seed(GROUND, 7, dirt);
        assertFalse(p.addStep(GROUND, 7), "START's call is already counted");
        assertTrue(p.addStep(GROUND, 8));
        assertFalse(p.addStep(GROUND, 8), "no second sample for call 8");
        assertEquals(Float.floatToIntBits(GROUND * 2.0F), Float.floatToIntBits(p.value()));
    }

    /** The hand-over keeps the clock; each later call adds exactly one sample to the delayed copy. */
    @Test
    void handOverKeepsTheClock() {
        Object dirt = new Object();
        MiningProgress active = new MiningProgress();
        MiningProgress delayed = new MiningProgress();
        active.seed(GROUND, 10, dirt); // START and STOP at once
        delayed.copyFrom(active);
        assertFalse(delayed.addStep(GROUND, 10));
        delayed.addStep(GROUND, 11);
        delayed.addStep(GROUND, 12);
        assertEquals(Float.floatToIntBits(GROUND * 3.0F), Float.floatToIntBits(delayed.value()));
        assertTrue(delayed.isOn(dirt));
    }

    /**
     * Review fix B: a break belongs to the block type it was tracked on. Abandoned, it is untracked and cannot be
     * started again (no re-seeding with credit from its old start) until a new START resets it.
     */
    @Test
    void anAbandonedBreakStaysOnVanillaUntilTheNextStart() {
        Object dirt = new Object();
        Object planks = new Object();
        MiningProgress p = new MiningProgress();
        p.seed(GROUND, 0, dirt);
        p.addStep(GROUND, 1);
        p.addStep(GROUND, 2);
        assertTrue(p.isOn(dirt));
        assertFalse(p.isOn(planks));
        p.abandon();
        assertFalse(p.isTracked());
        assertTrue(p.isAbandoned());
        assertFalse(p.isOn(dirt));
        assertFalse(p.startFrom(GROUND, 3, 2, planks), "not re-seeded");
        assertFalse(p.isTracked());
        MiningProgress copy = new MiningProgress();
        copy.copyFrom(p);
        assertTrue(copy.isAbandoned(), "the hand-over keeps it abandoned");
        p.reset(); // a new START
        assertFalse(p.isAbandoned());
        assertTrue(p.startFrom(GROUND, 1, 5, planks));
        assertTrue(p.isOn(planks));
    }

    /** The old W3b signature still agrees with vanilla's product (it is now the accumulator's constant-speed case). */
    @Test
    void oldSignatureIsTheConstantSpeedCase() {
        for (int elapsed = 0; elapsed < 5; elapsed++) {
            MiningProgress p = new MiningProgress();
            p.startFrom(GROUND, elapsed + 1);
            assertEquals(AllowanceWindow.slackNeeded(GROUND, elapsed, 7), AllowanceWindow.slackNeeded(p, GROUND, 7),
                    "elapsed " + elapsed);
        }
    }
}
