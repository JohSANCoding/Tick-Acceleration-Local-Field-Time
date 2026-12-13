package localfieldtime.client.ring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RingTimerTest {
    /** One client tick at normal rate. */
    private static final long TICK = 50L;

    private final RingTimer timer = new RingTimer();
    private long now = 1_000_000L;

    /** Moves real time on by {@code ms} (not paused) and runs one client tick, as {@code FieldRing.tick} does. */
    private void tickAfter(long ms, boolean active, int rate) {
        now += ms;
        timer.advance(now, false);
        timer.tick(active, rate, 8);
    }

    /** {@code n} client ticks at normal rate, 50 ms apart. */
    private void ticks(int n, boolean active, int rate) {
        for (int i = 0; i < n; i++) {
            tickAfter(TICK, active, rate);
        }
    }

    /** A frame {@code ms} after the last one. */
    private void frame(long ms, boolean paused) {
        now += ms;
        timer.advance(now, paused);
    }

    @Test
    void nothingBeforeAnyChange() {
        ticks(50, false, 0);
        assertFalse(timer.visible(false));
        assertFalse(timer.visible(true));
        assertEquals(0.0F, timer.alpha(false));
    }

    @Test
    void turningOnShowsRingForDurationThenHides() {
        tickAfter(TICK, true, 16);
        assertTrue(timer.visible(false));
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(16, timer.shownRate(false));
        assertEquals(8, timer.radius());
        ticks(29, true, 16);
        assertTrue(timer.visible(false));
        tickAfter(TICK, true, 16);
        assertFalse(timer.visible(false));
    }

    @Test
    void durationIsOneAndAHalfSecondsWithTheOldFade() {
        assertEquals(1500L, RingTimer.DURATION_MILLIS);
        assertEquals(500L, RingTimer.FADE_MILLIS);
    }

    /**
     * Starts a ring, then runs client ticks every {@code tickMillis} with a frame every millisecond in between, and
     * returns the unpaused milliseconds after the start at which the ring is first gone.
     */
    private long lifeWithTicksEvery(double tickMillis) {
        frame(0, false);
        timer.tick(false, 0, 8);
        tickAfter(0, true, 16); // the change: the ring starts now
        long start = now;
        double nextTick = tickMillis;
        int ticks = 0;
        while (timer.visible(false)) {
            frame(1, false);
            if (now - start >= nextTick) {
                timer.tick(true, 16, 8);
                ticks++;
                nextTick += tickMillis;
            }
            if (now - start > 10_000) {
                break;
            }
        }
        assertTrue(ticks > 0);
        return now - start;
    }

    @Test
    void lifeIsRealTimeAtEightTimes() {
        assertEquals(1500L, lifeWithTicksEvery(50.0 / 8)); // 160 ticks a second
    }

    @Test
    void lifeIsRealTimeAtNormalRate() {
        assertEquals(1500L, lifeWithTicksEvery(50.0));
    }

    @Test
    void lifeIsRealTimeAtAQuarter() {
        assertEquals(1500L, lifeWithTicksEvery(200.0)); // 5 ticks a second
    }

    @Test
    void fadeFollowsRealTimeNotTicks() {
        tickAfter(TICK, true, 16);
        // 8x: 160 client ticks of 6.25 ms make one second; the ring is then at full strength with 500 ms left.
        for (int i = 0; i < 160; i++) {
            frame(i % 4 == 0 ? 7 : 6, false); // 6.25 ms on average
            timer.tick(true, 16, 8);
        }
        assertEquals(1500L - 1000L, timer.remainingMillis(), 1L);
        assertTrue(timer.visible(false));
        frame(250, false);
        assertEquals(0.5F, timer.alpha(false), 0.01F);
    }

    @Test
    void pausedTimeIsNotCounted() {
        tickAfter(TICK, true, 16);
        frame(1000, false);
        assertEquals(500L, timer.remainingMillis());
        for (int i = 0; i < 600; i++) {
            frame(16, true); // ten seconds behind the pause screen
        }
        assertEquals(500L, timer.remainingMillis());
        assertTrue(timer.visible(false));
        assertEquals(1.0F, timer.alpha(false));
        frame(499, false);
        assertTrue(timer.visible(false));
        frame(1, false);
        assertFalse(timer.visible(false));
    }

    @Test
    void rateChangeRestartsRing() {
        tickAfter(TICK, true, 16);
        ticks(20, true, 16);
        tickAfter(TICK, true, 32);
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(32, timer.shownRate(false));
        assertEquals(1.0F, timer.alpha(false));
        ticks(29, true, 32);
        assertTrue(timer.visible(false));
        tickAfter(TICK, true, 32);
        assertFalse(timer.visible(false));
    }

    @Test
    void restartWhileFadingGivesAFullRingAgain() {
        tickAfter(TICK, true, 16);
        frame(1200, false);
        assertTrue(timer.alpha(false) < 1.0F);
        tickAfter(0, false, 0);
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(1.0F, timer.alpha(false));
        assertEquals(0, timer.shownRate(false));
    }

    @Test
    void turningOffShowsANeutralRing() {
        tickAfter(TICK, true, 16);
        ticks(40, true, 16);
        assertFalse(timer.visible(false));
        tickAfter(TICK, false, 0);
        assertTrue(timer.visible(false));
        assertEquals(0, timer.shownRate(false));
        assertEquals(8, timer.radius());
    }

    @Test
    void fadesOverTheLastHalfSecond() {
        tickAfter(TICK, true, 16);
        assertEquals(1.0F, timer.alpha(false));
        ticks(20, true, 16);
        assertEquals(RingTimer.FADE_MILLIS, timer.remainingMillis());
        assertEquals(1.0F, timer.alpha(false));
        frame(25, false); // half a tick at normal rate
        assertEquals(0.95F, timer.alpha(false), 1e-6);
        frame(25, false);
        ticks(8, true, 16);
        assertEquals(0.1F, timer.alpha(false), 1e-6);
        frame(50, false);
        assertEquals(0.0F, timer.alpha(false));
    }

    @Test
    void persistentKeepsRingWhileOn() {
        tickAfter(TICK, true, 2);
        ticks(200, true, 2);
        assertFalse(timer.visible(false));
        assertTrue(timer.visible(true));
        assertEquals(1.0F, timer.alpha(true));
        assertEquals(2, timer.shownRate(true));
        tickAfter(TICK, false, 0);
        assertTrue(timer.visible(true)); // brief "off" ring still shown
        assertEquals(0, timer.shownRate(true));
        ticks(30, false, 0);
        assertFalse(timer.visible(true));
    }

    @Test
    void unknownRadiusKeepsLastAndNoRingWithoutOne() {
        timer.tick(true, 16, 0);
        assertFalse(timer.visible(false)); // no radius known yet
        timer.tick(true, 16, 8);
        timer.tick(false, 0, 0);
        assertEquals(8, timer.radius());
        assertTrue(timer.visible(false));
    }

    @Test
    void transferWhileTheRingIsActiveShowsNoRingAfterwards() {
        tickAfter(TICK, true, 16);
        ticks(5, true, 16);
        assertTrue(timer.visible(false));
        // Dimension change: the client drops the own state (off) until the new dimension's list arrives.
        timer.onClone();
        assertFalse(timer.visible(false));
        assertFalse(timer.visible(true));
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(false), "no 'turned off' ring at the arrival point");
        assertFalse(timer.visible(true));
        ticks(40, false, 0);
        assertFalse(timer.visible(true));
        assertEquals(8, timer.radius(), "the server's radius is kept");
    }

    @Test
    void transferWhileTheRingIsFadingShowsNoRingAfterwards() {
        tickAfter(TICK, true, 16);
        tickAfter(TICK, false, 0); // turned off: white ring
        ticks(23, false, 0);
        assertTrue(timer.alpha(false) > 0.0F && timer.alpha(false) < 1.0F, "fading");
        timer.onClone();
        assertFalse(timer.visible(false), "a fading ring does not travel with the player");
        assertEquals(0.0F, timer.alpha(false));
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(false));
    }

    @Test
    void transferWithPersistentOutlineAndActiveFieldShowsNothingOnceTheFieldIsGone() {
        tickAfter(TICK, true, 16);
        ticks(100, true, 16);
        assertTrue(timer.visible(true));
        timer.onClone();
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(true));
    }

    @Test
    void afterATransferAChangeRingsAgainAndAnInPlaceOffStillFlashesWhite() {
        tickAfter(TICK, true, 16);
        timer.onClone();
        tickAfter(TICK, false, 0); // arrival, own state dropped: settles silently
        tickAfter(TICK, true, 32); // turned on in the new dimension
        assertTrue(timer.visible(false));
        assertEquals(32, timer.shownRate(false));
        ticks(40, true, 32);
        tickAfter(TICK, false, 0); // turned off in place
        assertTrue(timer.visible(false));
        assertEquals(0, timer.shownRate(false), "neutral (white) 'turned off' ring");
        assertEquals(1.0F, timer.alpha(false));
    }

    @Test
    void resetClearsEverything() {
        tickAfter(TICK, true, 16);
        timer.reset();
        assertFalse(timer.visible(true));
        assertEquals(0, timer.radius());
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(false)); // off after reset is not a change
    }
}
