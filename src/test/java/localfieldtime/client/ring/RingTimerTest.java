package localfieldtime.client.ring;

import static localfieldtime.client.ring.RingMode.FAINT;
import static localfieldtime.client.ring.RingMode.FLASH;
import static localfieldtime.client.ring.RingMode.FULL;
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
        assertFalse(timer.visible(FLASH));
        assertFalse(timer.visible(FULL));
        assertFalse(timer.visible(FAINT));
        assertEquals(0.0F, timer.alpha(FLASH));
        assertEquals(0.0F, timer.alpha(FAINT));
    }

    @Test
    void turningOnShowsRingForDurationThenHides() {
        tickAfter(TICK, true, 16);
        assertTrue(timer.visible(FLASH));
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(16, timer.shownRate(FLASH));
        assertEquals(8, timer.radius());
        ticks(29, true, 16);
        assertTrue(timer.visible(FLASH));
        tickAfter(TICK, true, 16);
        assertFalse(timer.visible(FLASH));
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
        while (timer.visible(FLASH)) {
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
        assertTrue(timer.visible(FLASH));
        frame(250, false);
        assertEquals(0.5F, timer.alpha(FLASH), 0.01F);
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
        assertTrue(timer.visible(FLASH));
        assertEquals(1.0F, timer.alpha(FLASH));
        frame(499, false);
        assertTrue(timer.visible(FLASH));
        frame(1, false);
        assertFalse(timer.visible(FLASH));
    }

    @Test
    void rateChangeRestartsRing() {
        tickAfter(TICK, true, 16);
        ticks(20, true, 16);
        tickAfter(TICK, true, 32);
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(32, timer.shownRate(FLASH));
        assertEquals(1.0F, timer.alpha(FLASH));
        ticks(29, true, 32);
        assertTrue(timer.visible(FLASH));
        tickAfter(TICK, true, 32);
        assertFalse(timer.visible(FLASH));
    }

    @Test
    void restartWhileFadingGivesAFullRingAgain() {
        tickAfter(TICK, true, 16);
        frame(1200, false);
        assertTrue(timer.alpha(FLASH) < 1.0F);
        tickAfter(0, false, 0);
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(1.0F, timer.alpha(FLASH));
        assertEquals(0, timer.shownRate(FLASH));
    }

    @Test
    void turningOffShowsANeutralRing() {
        tickAfter(TICK, true, 16);
        ticks(40, true, 16);
        assertFalse(timer.visible(FLASH));
        tickAfter(TICK, false, 0);
        assertTrue(timer.visible(FLASH));
        assertEquals(0, timer.shownRate(FLASH));
        assertEquals(8, timer.radius());
    }

    @Test
    void fadesOverTheLastHalfSecond() {
        tickAfter(TICK, true, 16);
        assertEquals(1.0F, timer.alpha(FLASH));
        ticks(20, true, 16);
        assertEquals(RingTimer.FADE_MILLIS, timer.remainingMillis());
        assertEquals(1.0F, timer.alpha(FLASH));
        frame(25, false); // half a tick at normal rate
        assertEquals(0.95F, timer.alpha(FLASH), 1e-6);
        frame(25, false);
        ticks(8, true, 16);
        assertEquals(0.1F, timer.alpha(FLASH), 1e-6);
        frame(50, false);
        assertEquals(0.0F, timer.alpha(FLASH));
    }

    @Test
    void fullKeepsRingWhileOn() {
        tickAfter(TICK, true, 2);
        ticks(200, true, 2);
        assertFalse(timer.visible(FLASH));
        assertTrue(timer.visible(FULL));
        assertEquals(1.0F, timer.alpha(FULL));
        assertEquals(2, timer.shownRate(FULL));
        tickAfter(TICK, false, 0);
        assertTrue(timer.visible(FULL)); // brief "off" ring still shown
        assertEquals(0, timer.shownRate(FULL));
        ticks(30, false, 0);
        assertFalse(timer.visible(FULL));
    }

    @Test
    void unknownRadiusKeepsLastAndNoRingWithoutOne() {
        timer.tick(true, 16, 0);
        assertFalse(timer.visible(FLASH)); // no radius known yet
        assertFalse(timer.visible(FAINT));
        assertEquals(0.0F, timer.alpha(FAINT));
        timer.tick(true, 16, 8);
        timer.tick(false, 0, 0);
        assertEquals(8, timer.radius());
        assertTrue(timer.visible(FLASH));
    }

    @Test
    void transferWhileTheRingIsActiveShowsNoRingAfterwards() {
        tickAfter(TICK, true, 16);
        ticks(5, true, 16);
        assertTrue(timer.visible(FLASH));
        // Dimension change: the client drops the own state (off) until the new dimension's list arrives.
        timer.onClone();
        assertFalse(timer.visible(FLASH));
        assertFalse(timer.visible(FULL));
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(FLASH), "no 'turned off' ring at the arrival point");
        assertFalse(timer.visible(FULL));
        ticks(40, false, 0);
        assertFalse(timer.visible(FULL));
        assertEquals(8, timer.radius(), "the server's radius is kept");
    }

    @Test
    void transferWhileTheRingIsFadingShowsNoRingAfterwards() {
        tickAfter(TICK, true, 16);
        tickAfter(TICK, false, 0); // turned off: white ring
        ticks(23, false, 0);
        assertTrue(timer.alpha(FLASH) > 0.0F && timer.alpha(FLASH) < 1.0F, "fading");
        timer.onClone();
        assertFalse(timer.visible(FLASH), "a fading ring does not travel with the player");
        assertEquals(0.0F, timer.alpha(FLASH));
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(FLASH));
    }

    @Test
    void transferWithFullRingAndActiveFieldShowsNothingOnceTheFieldIsGone() {
        tickAfter(TICK, true, 16);
        ticks(100, true, 16);
        assertTrue(timer.visible(FULL));
        timer.onClone();
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(FULL));
    }

    @Test
    void afterATransferAChangeRingsAgainAndAnInPlaceOffStillFlashesWhite() {
        tickAfter(TICK, true, 16);
        timer.onClone();
        tickAfter(TICK, false, 0); // arrival, own state dropped: settles silently
        tickAfter(TICK, true, 32); // turned on in the new dimension
        assertTrue(timer.visible(FLASH));
        assertEquals(32, timer.shownRate(FLASH));
        ticks(40, true, 32);
        tickAfter(TICK, false, 0); // turned off in place
        assertTrue(timer.visible(FLASH));
        assertEquals(0, timer.shownRate(FLASH), "neutral (white) 'turned off' ring");
        assertEquals(1.0F, timer.alpha(FLASH));
    }

    @Test
    void faintStaysAtTheFaintLevelWhileOnAfterTheFlash() {
        tickAfter(TICK, true, 16);
        assertEquals(1.0F, timer.alpha(FAINT));
        ticks(200, true, 16);
        assertFalse(timer.visible(FLASH));
        assertTrue(timer.visible(FAINT));
        assertEquals(RingTimer.FAINT_ALPHA, timer.alpha(FAINT));
        assertEquals(16, timer.shownRate(FAINT));
    }

    @Test
    void faintFlashFadesFromFullDownToTheFaintLevel() {
        tickAfter(TICK, true, 16);
        float last = timer.alpha(FAINT);
        assertEquals(1.0F, last);
        for (int i = 0; i < 2000; i++) {
            frame(1, false);
            float alpha = timer.alpha(FAINT);
            assertTrue(alpha <= last, "never brightens while fading");
            assertTrue(alpha >= RingTimer.FAINT_ALPHA, "never below the faint level");
            last = alpha;
        }
        assertEquals(RingTimer.FAINT_ALPHA, last);
        assertTrue(timer.visible(FAINT));
    }

    @Test
    void faintFadeIsHalfwayWithHalfTheFadeLeft() {
        tickAfter(TICK, true, 16);
        frame(RingTimer.DURATION_MILLIS - RingTimer.FADE_MILLIS / 2, false);
        float half = RingTimer.FAINT_ALPHA + (1.0F - RingTimer.FAINT_ALPHA) * 0.5F;
        assertEquals(half, timer.alpha(FAINT), 1e-6);
    }

    @Test
    void rateChangeWhileFaintFlashesAgain() {
        tickAfter(TICK, true, 16);
        ticks(40, true, 16);
        assertEquals(RingTimer.FAINT_ALPHA, timer.alpha(FAINT));
        tickAfter(TICK, true, 32);
        assertEquals(RingTimer.DURATION_MILLIS, timer.remainingMillis());
        assertEquals(1.0F, timer.alpha(FAINT));
        assertEquals(32, timer.shownRate(FAINT));
        ticks(40, true, 32);
        assertEquals(RingTimer.FAINT_ALPHA, timer.alpha(FAINT));
        assertEquals(32, timer.shownRate(FAINT));
    }

    @Test
    void turningOffWhileFaintFlashesANeutralRingThatFadesToNothing() {
        tickAfter(TICK, true, 16);
        ticks(40, true, 16);
        tickAfter(TICK, false, 0);
        assertTrue(timer.visible(FAINT));
        assertEquals(0, timer.shownRate(FAINT));
        assertEquals(1.0F, timer.alpha(FAINT));
        frame(RingTimer.DURATION_MILLIS - 100, false);
        assertEquals(0.2F, timer.alpha(FAINT), 1e-6); // below the faint level: the field is off
        frame(99, false);
        assertTrue(timer.visible(FAINT));
        frame(1, false);
        assertEquals(0.0F, timer.alpha(FAINT));
        assertFalse(timer.visible(FAINT));
    }

    @Test
    void transferWhileFaintShowsNoFlashButTheFaintLevelOnceTheStateIsTaken() {
        tickAfter(TICK, true, 16);
        ticks(40, true, 16);
        timer.onClone();
        assertFalse(timer.visible(FAINT));
        tickAfter(TICK, true, 16); // the own field's state as found on arrival
        assertEquals(0L, timer.remainingMillis(), "no flash on arrival");
        assertTrue(timer.visible(FAINT));
        assertEquals(RingTimer.FAINT_ALPHA, timer.alpha(FAINT));
        assertEquals(16, timer.shownRate(FAINT));
        assertFalse(timer.visible(FLASH));
    }

    @Test
    void transferWhileFaintWithTheFieldGoneShowsNothing() {
        tickAfter(TICK, true, 16);
        ticks(40, true, 16);
        timer.onClone();
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(FAINT), "no 'turned off' ring at the arrival point");
        ticks(40, false, 0);
        assertFalse(timer.visible(FAINT));
    }

    @Test
    void pausedTimeDoesNotAdvanceTheFaintFlash() {
        tickAfter(TICK, true, 16);
        frame(RingTimer.DURATION_MILLIS - RingTimer.FADE_MILLIS / 2, false);
        float before = timer.alpha(FAINT);
        assertTrue(before > RingTimer.FAINT_ALPHA && before < 1.0F);
        for (int i = 0; i < 600; i++) {
            frame(16, true);
        }
        assertEquals(before, timer.alpha(FAINT));
        frame(RingTimer.FADE_MILLIS / 2, false);
        assertEquals(RingTimer.FAINT_ALPHA, timer.alpha(FAINT));
    }

    @Test
    void resetClearsEverything() {
        tickAfter(TICK, true, 16);
        timer.reset();
        assertFalse(timer.visible(FULL));
        assertEquals(0, timer.radius());
        tickAfter(TICK, false, 0);
        assertFalse(timer.visible(FLASH)); // off after reset is not a change
    }
}
