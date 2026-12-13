package localtime.client.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit W3b, review point 2: short jump and sneak taps at slow client rates. */
class TapLatchTest {
    /**
     * A key held from {@code downMs} to {@code upMs}, local-player ticks every {@code tickMs} from 0 to
     * {@code endMs}: vanilla samples {@code isDown} at each tick, the press event at {@code downMs} goes to the latch.
     * Returns, per tick, whether jumping was true after the latch.
     */
    private static List<Boolean> jumpTicks(TapLatch latch, int downMs, int upMs, int tickMs, int endMs,
            boolean screenAtPress) {
        List<Boolean> out = new ArrayList<>();
        boolean pressed = false;
        for (int t = 0; t <= endMs; t += tickMs) {
            if (!pressed && downMs < t) {
                latch.press(TapLatch.Key.JUMP, !screenAtPress, false);
                pressed = true;
            }
            boolean sampled = !screenAtPress && t >= downMs && t < upMs;
            out.add(latch.apply(sampled, false, true).jumping());
        }
        return out;
    }

    private static long count(List<Boolean> ticks) {
        return ticks.stream().filter(b -> b).count();
    }

    @Test
    void aSeventyFiveMillisecondTapBetweenSlowTicksGivesExactlyOneJumpingTick() {
        // 1/4x: ticks 200 ms apart; tap from 50 ms to 125 ms, released before the tick at 200 ms.
        List<Boolean> ticks = jumpTicks(new TapLatch(), 50, 125, 200, 1000, false);
        assertEquals(1, count(ticks), ticks.toString());
        assertTrue(ticks.get(1), "the tick after the tap: " + ticks);
    }

    @Test
    void withoutTheLatchVanillaWouldMissIt() {
        // The same tap sampled by isDown only.
        int jumping = 0;
        for (int t = 0; t <= 1000; t += 200) {
            if (t >= 50 && t < 125) {
                jumping++;
            }
        }
        assertEquals(0, jumping);
    }

    @Test
    void aHeldKeyBehavesAsVanilla() {
        // Held from 50 ms to 650 ms: vanilla samples true at 200, 400 and 600.
        TapLatch latch = new TapLatch();
        List<Boolean> ticks = jumpTicks(latch, 50, 650, 200, 1000, false);
        assertEquals(List.of(false, true, true, true, false, false), ticks);
        // Held across a tick at normal speed (50 ms ticks): same as the samples.
        List<Boolean> normal = jumpTicks(new TapLatch(), 60, 160, 50, 300, false);
        assertEquals(List.of(false, false, true, true, false, false, false), normal);
    }

    @Test
    void severalTapsBetweenTwoTicksGiveOneTick() {
        TapLatch latch = new TapLatch();
        latch.press(TapLatch.Key.JUMP, true, false);
        latch.press(TapLatch.Key.JUMP, true, false);
        latch.press(TapLatch.Key.JUMP, true, false);
        assertTrue(latch.apply(false, false, true).jumping());
        assertFalse(latch.apply(false, false, true).jumping(), "the next tick has nothing latched");
    }

    @Test
    void aTapWhileAScreenIsOpenProducesNothing() {
        List<Boolean> ticks = jumpTicks(new TapLatch(), 50, 125, 200, 1000, true);
        assertEquals(0, count(ticks));
        TapLatch latch = new TapLatch();
        assertFalse(latch.press(TapLatch.Key.SNEAK, false, false));
        assertFalse(latch.apply(false, false, true).shiftKeyDown());
    }

    @Test
    void aScreenOpenedBeforeTheTickDropsTheLatch() {
        TapLatch latch = new TapLatch();
        latch.press(TapLatch.Key.JUMP, true, false);
        TapLatch.Result r = latch.apply(false, false, false);
        assertFalse(r.jumping());
        assertFalse(latch.latched(TapLatch.Key.JUMP), "dropped, not kept for later");
    }

    @Test
    void sneakTapIsLatchedButNotInToggleMode() {
        TapLatch latch = new TapLatch();
        assertTrue(latch.press(TapLatch.Key.SNEAK, true, false));
        TapLatch.Result r = latch.apply(false, false, true);
        assertTrue(r.shiftKeyDown());
        assertFalse(r.jumping(), "only the pressed key");
        assertFalse(latch.press(TapLatch.Key.SNEAK, true, true), "toggle crouch: the toggled state is sampled");
        assertFalse(latch.apply(false, false, true).shiftKeyDown());
    }

    @Test
    void nothingIsLatchedAcrossLogout() {
        TapLatch latch = new TapLatch();
        latch.press(TapLatch.Key.JUMP, true, false);
        latch.press(TapLatch.Key.SNEAK, true, false);
        latch.clear(); // logout
        TapLatch.Result r = latch.apply(false, false, true);
        assertFalse(r.jumping());
        assertFalse(r.shiftKeyDown());
    }

    @Test
    void withNoFieldOrAFastClientATapBetweenTicksIsMissedAsInVanilla() {
        for (int clientRate : new int[] {4, 8, 16, 32}) {
            TapLatch latch = new TapLatch();
            boolean use = TapLatch.applies(clientRate, true);
            assertFalse(use, "rate " + clientRate);
            assertFalse(latch.press(TapLatch.Key.JUMP, use, false));
            assertFalse(latch.press(TapLatch.Key.SNEAK, use, false));
            TapLatch.Result r = latch.apply(false, false, use);
            assertFalse(r.jumping());
            assertFalse(r.shiftKeyDown());
        }
        assertTrue(TapLatch.applies(1, true));
        assertTrue(TapLatch.applies(2, true));
        assertFalse(TapLatch.applies(1, false));
    }

    @Test
    void aTapPendingWhenTheClientStopsBeingSlowIsDropped() {
        TapLatch latch = new TapLatch();
        assertTrue(latch.press(TapLatch.Key.JUMP, TapLatch.applies(1, true), false));
        assertFalse(latch.apply(false, false, TapLatch.applies(4, true)).jumping()); // the field was switched off
        assertFalse(latch.apply(false, false, TapLatch.applies(1, true)).jumping()); // and nothing is left for later
    }
}
