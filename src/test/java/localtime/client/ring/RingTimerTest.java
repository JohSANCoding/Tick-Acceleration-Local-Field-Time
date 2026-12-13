package localtime.client.ring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RingTimerTest {
    private final RingTimer timer = new RingTimer();

    private void ticks(int n, boolean active, int rate) {
        for (int i = 0; i < n; i++) {
            timer.tick(active, rate, 8);
        }
    }

    @Test
    void nothingBeforeAnyChange() {
        ticks(50, false, 0);
        assertFalse(timer.visible(false));
        assertFalse(timer.visible(true));
        assertEquals(0.0F, timer.alpha(0.5F, false));
    }

    @Test
    void turningOnShowsRingForDurationThenHides() {
        timer.tick(true, 16, 8);
        assertTrue(timer.visible(false));
        assertEquals(RingTimer.DURATION_TICKS, timer.remaining());
        assertEquals(16, timer.shownRate(false));
        assertEquals(8, timer.radius());
        ticks(RingTimer.DURATION_TICKS - 1, true, 16);
        assertTrue(timer.visible(false));
        timer.tick(true, 16, 8);
        assertFalse(timer.visible(false));
    }

    @Test
    void durationIsAboutOneAndAHalfSeconds() {
        assertEquals(30, RingTimer.DURATION_TICKS);
    }

    @Test
    void rateChangeRestartsRing() {
        timer.tick(true, 16, 8);
        ticks(20, true, 16);
        timer.tick(true, 32, 8);
        assertEquals(RingTimer.DURATION_TICKS, timer.remaining());
        assertEquals(32, timer.shownRate(false));
    }

    @Test
    void turningOffShowsANeutralRing() {
        timer.tick(true, 16, 8);
        ticks(40, true, 16);
        assertFalse(timer.visible(false));
        timer.tick(false, 0, 8);
        assertTrue(timer.visible(false));
        assertEquals(0, timer.shownRate(false));
        assertEquals(8, timer.radius());
    }

    @Test
    void fadesOverLastTicks() {
        timer.tick(true, 16, 8);
        assertEquals(1.0F, timer.alpha(0.0F, false));
        ticks(RingTimer.DURATION_TICKS - RingTimer.FADE_TICKS, true, 16);
        assertEquals(RingTimer.FADE_TICKS, timer.remaining());
        assertEquals(1.0F, timer.alpha(0.0F, false));
        assertEquals(0.95F, timer.alpha(0.5F, false), 1e-6);
        ticks(RingTimer.FADE_TICKS - 1, true, 16);
        assertEquals(0.1F, timer.alpha(0.0F, false), 1e-6);
        assertEquals(0.0F, timer.alpha(1.0F, false));
    }

    @Test
    void persistentKeepsRingWhileOn() {
        timer.tick(true, 2, 8);
        ticks(200, true, 2);
        assertFalse(timer.visible(false));
        assertTrue(timer.visible(true));
        assertEquals(1.0F, timer.alpha(0.7F, true));
        assertEquals(2, timer.shownRate(true));
        timer.tick(false, 0, 8);
        assertTrue(timer.visible(true)); // brief "off" ring still shown
        assertEquals(0, timer.shownRate(true));
        ticks(RingTimer.DURATION_TICKS, false, 0);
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
        timer.tick(true, 16, 8);
        ticks(5, true, 16);
        assertTrue(timer.visible(false));
        // Dimension change: the client drops the own state (off) until the new dimension's list arrives.
        timer.onClone();
        assertFalse(timer.visible(false));
        assertFalse(timer.visible(true));
        timer.tick(false, 0, 8);
        assertFalse(timer.visible(false), "no 'turned off' ring at the arrival point");
        assertFalse(timer.visible(true));
        ticks(40, false, 0);
        assertFalse(timer.visible(true));
        assertEquals(8, timer.radius(), "the server's radius is kept");
    }

    @Test
    void transferWhileTheRingIsFadingShowsNoRingAfterwards() {
        timer.tick(true, 16, 8);
        timer.tick(false, 0, 8); // turned off: white ring
        ticks(RingTimer.DURATION_TICKS - RingTimer.FADE_TICKS + 3, false, 0);
        assertTrue(timer.alpha(0.0F, false) > 0.0F && timer.alpha(0.0F, false) < 1.0F, "fading");
        timer.onClone();
        assertFalse(timer.visible(false), "a fading ring does not travel with the player");
        assertEquals(0.0F, timer.alpha(0.0F, false));
        timer.tick(false, 0, 8);
        assertFalse(timer.visible(false));
    }

    @Test
    void transferWithPersistentOutlineAndActiveFieldShowsNothingOnceTheFieldIsGone() {
        timer.tick(true, 16, 8);
        ticks(100, true, 16);
        assertTrue(timer.visible(true));
        timer.onClone();
        timer.tick(false, 0, 8);
        assertFalse(timer.visible(true));
    }

    @Test
    void afterATransferAChangeRingsAgainAndAnInPlaceOffStillFlashesWhite() {
        timer.tick(true, 16, 8);
        timer.onClone();
        timer.tick(false, 0, 8); // arrival, own state dropped: settles silently
        timer.tick(true, 32, 8); // turned on in the new dimension
        assertTrue(timer.visible(false));
        assertEquals(32, timer.shownRate(false));
        ticks(40, true, 32);
        timer.tick(false, 0, 8); // turned off in place
        assertTrue(timer.visible(false));
        assertEquals(0, timer.shownRate(false), "neutral (white) 'turned off' ring");
        assertEquals(1.0F, timer.alpha(0.0F, false));
    }

    @Test
    void resetClearsEverything() {
        timer.tick(true, 16, 8);
        timer.reset();
        assertFalse(timer.visible(true));
        assertEquals(0, timer.radius());
        timer.tick(false, 0, 8);
        assertFalse(timer.visible(false)); // off after reset is not a change
    }
}
