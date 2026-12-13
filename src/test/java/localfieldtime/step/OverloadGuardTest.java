package localfieldtime.step;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import localfieldtime.client.text.EnUs;
import localfieldtime.client.text.Message;
import org.junit.jupiter.api.Test;

/** The overload window. */
class OverloadGuardTest {
    private static final long MS = 1_000_000L;
    private static final long BUDGET = 30 * MS;
    private static final int W = OverloadGuard.WINDOW;

    @Test
    void windowIsFortyTicks() {
        assertEquals(40, W);
    }

    @Test
    void belowOrAtBudgetNeverTrips() {
        OverloadGuard g = new OverloadGuard();
        for (int i = 0; i < 10 * W; i++) {
            // 29 and 31 ms in turn: every full window averages exactly the budget, which is not above it
            assertEquals(-1, g.record(i % 2 == 0 ? 29 * MS : 31 * MS, BUDGET), "tick " + i);
        }
        assertEquals(0, g.trips());
        assertEquals(W, g.size());
        OverloadGuard h = new OverloadGuard();
        for (int i = 0; i < 3 * W; i++) {
            assertEquals(-1, h.record(BUDGET, BUDGET), "exactly at the budget is not above it");        }
        assertEquals(0, h.trips());
    }

    @Test
    void oneHugeTickInAQuietWindowTripsOnlyIfTheAverageExceedsTheBudget() {
        OverloadGuard g = new OverloadGuard();
        // 39 quiet ticks and one of 40 * 30 ms: the average is exactly the budget, not above it.
        for (int i = 0; i < W - 1; i++) {
            assertEquals(-1, g.record(0, BUDGET));
        }
        assertEquals(-1, g.record(W * BUDGET, BUDGET));
        // Rolling on with quiet ticks: the spike leaves the window, never trips.
        for (int i = 0; i < 2 * W; i++) {
            assertEquals(-1, g.record(0, BUDGET));
        }
        assertEquals(0, g.trips());
        // One nanosecond more and the average passes the budget.
        OverloadGuard h = new OverloadGuard();
        for (int i = 0; i < W - 1; i++) {
            assertEquals(-1, h.record(0, BUDGET));
        }
        assertEquals(BUDGET, h.record(W * BUDGET + 1, BUDGET));
        assertEquals(1, h.trips());
    }

    @Test
    void aSpikeBeforeTheWindowIsFullDoesNotTripEarly() {
        OverloadGuard g = new OverloadGuard();
        assertEquals(-1, g.record(1000 * BUDGET, BUDGET));
        for (int i = 0; i < W - 2; i++) {
            assertEquals(-1, g.record(0, BUDGET), "window not full yet");
        }
        assertEquals(W - 1, g.size());
        assertEquals((1000 * BUDGET) / W, g.record(0, BUDGET), "trips when the window fills");
    }

    @Test
    void sustainedOverloadTripsExactlyWhenTheAverageFirstExceedsTheBudget() {
        OverloadGuard g = new OverloadGuard();
        // A full quiet window, then 45 ms ticks: the sum passes 40 * 30 ms when 45 * k > 1200, that is at k = 27.
        for (int i = 0; i < W; i++) {
            assertEquals(-1, g.record(0, BUDGET));
        }
        for (int k = 1; k <= 26; k++) {
            assertEquals(-1, g.record(45 * MS, BUDGET), "k = " + k);
        }
        assertEquals(27 * 45 * MS / W, g.record(45 * MS, BUDGET));
        assertEquals(1, g.trips());
        assertEquals(27 * 45 * MS / W, g.lastTripAverage());
    }

    @Test
    void aTripClearsTheWindowAndTheNextTripNeedsAnotherFullWindow() {
        OverloadGuard g = new OverloadGuard();
        for (int i = 0; i < W - 1; i++) {
            assertEquals(-1, g.record(50 * MS, BUDGET));
        }
        assertEquals(50 * MS, g.record(50 * MS, BUDGET));
        assertEquals(0, g.size());
        assertEquals(0, g.sum());
        for (int i = 0; i < W - 1; i++) {
            assertEquals(-1, g.record(50 * MS, BUDGET), "after the trip, tick " + i);
        }
        assertEquals(50 * MS, g.record(50 * MS, BUDGET));
        assertEquals(2, g.trips());
    }

    @Test
    void budgetZeroOrLessNeverTrips() {
        for (long budget : new long[] {0, -1, Long.MIN_VALUE}) {
            OverloadGuard g = new OverloadGuard();
            for (int i = 0; i < 5 * W; i++) {
                assertEquals(-1, g.record(1000 * MS, budget));
            }
            assertEquals(0, g.trips());
        }
    }

    @Test
    void negativeSamplesCountAsZeroAndHugeBudgetsDoNotOverflow() {
        OverloadGuard g = new OverloadGuard();
        for (int i = 0; i < 2 * W; i++) {
            assertEquals(-1, g.record(-5 * MS, 1));
        }
        assertEquals(0, g.sum());
        OverloadGuard h = new OverloadGuard();
        for (int i = 0; i < 2 * W; i++) {
            assertEquals(-1, h.record(Long.MAX_VALUE / (4L * W), Long.MAX_VALUE));
        }
    }

    @Test
    void millisecondsWithOneDecimal() {
        assertEquals("41.3", OverloadGuard.millisOneDecimal(41_300_000L));
        assertEquals("30.0", OverloadGuard.millisOneDecimal(30 * MS));
        assertEquals("0.1", OverloadGuard.millisOneDecimal(123_456L));
    }

    @Test
    void messageFallbackMatchesTheEnglishLangEntry() {
        String english = EnUs.entries().get(OverloadGuard.MESSAGE_KEY);
        assertEquals(OverloadGuard.MESSAGE_FALLBACK, english);
        String text = EnUs.render(new Message(OverloadGuard.MESSAGE_KEY, List.of("41.3", "30")));
        assertEquals("Local Field Time: fields in this dimension were switched off. "
                + "Their extra steps took 41.3 ms per tick"
                + " on average (limit 30 ms).", text);
        assertTrue(text.contains("41.3"));
    }
}
