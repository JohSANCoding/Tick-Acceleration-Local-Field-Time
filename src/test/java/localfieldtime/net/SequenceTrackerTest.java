package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SequenceTrackerTest {
    private final SequenceTracker<String> tracker = new SequenceTracker<>();

    @ParameterizedTest
    @ValueSource(ints = {1, 0, -1, 42, Integer.MAX_VALUE, Integer.MIN_VALUE})
    void firstRequestIsAcceptedWhateverItsNumber(int first) {
        assertTrue(tracker.tryAccept("a", first));
        assertEquals(OptionalInt.of(first), tracker.lastAccepted("a"));
    }

    @Test
    void increasingSequenceIsAccepted() {
        for (int s = 1; s <= 100; s++) {
            assertTrue(tracker.tryAccept("a", s), "sequence " + s);
        }
    }

    @Test
    void equalSequenceIsStaleAndRecordsNothing() {
        assertTrue(tracker.tryAccept("a", 5));
        assertFalse(tracker.tryAccept("a", 5));
        assertEquals(OptionalInt.of(5), tracker.lastAccepted("a"));
    }

    @Test
    void olderSequenceIsStaleAndRecordsNothing() {
        assertTrue(tracker.tryAccept("a", 5));
        assertFalse(tracker.tryAccept("a", 4));
        assertFalse(tracker.tryAccept("a", Integer.MIN_VALUE + 6)); // exactly 2^31 + 1 steps ahead = 2^31 - 1 behind
        assertEquals(OptionalInt.of(5), tracker.lastAccepted("a"));
        assertTrue(tracker.tryAccept("a", 6));
    }

    @Test
    void gapsAreAccepted() {
        assertTrue(tracker.tryAccept("a", 1));
        assertTrue(tracker.tryAccept("a", 1000));
        assertFalse(tracker.tryAccept("a", 999));
    }

    @Test
    void wrapAroundFromMaxToMinIsNewer() {
        assertTrue(tracker.tryAccept("a", Integer.MAX_VALUE));
        assertTrue(tracker.tryAccept("a", Integer.MIN_VALUE)); // MAX_VALUE + 1 with int overflow
        assertTrue(tracker.tryAccept("a", Integer.MIN_VALUE + 1));
        assertFalse(tracker.tryAccept("a", Integer.MAX_VALUE), "the number before the wrap is now behind");
    }

    @Test
    void wrapAroundThroughZeroIsNewer() {
        assertTrue(tracker.tryAccept("a", -2));
        assertTrue(tracker.tryAccept("a", -1));
        assertTrue(tracker.tryAccept("a", 0));
        assertTrue(tracker.tryAccept("a", 1));
        assertFalse(tracker.tryAccept("a", -1));
    }

    @Test
    void halfCircleBoundary() {
        // 2^31 - 1 steps ahead is newer; exactly 2^31 steps ahead is not (it is equally far behind).
        assertTrue(SequenceTracker.isNewer(Integer.MAX_VALUE, 0));
        assertFalse(SequenceTracker.isNewer(Integer.MIN_VALUE, 0));
        assertFalse(SequenceTracker.isNewer(0, Integer.MIN_VALUE));
        assertTrue(SequenceTracker.isNewer(Integer.MIN_VALUE + 1, 2)); // 2^31 - 1 ahead, across the wrap
        assertFalse(SequenceTracker.isNewer(Integer.MIN_VALUE + 2, 2)); // exactly 2^31 ahead
    }

    @Test
    void stalenessAtTheHalfCircleBoundaryInTheTracker() {
        assertTrue(tracker.tryAccept("a", 0));
        assertFalse(tracker.tryAccept("a", Integer.MIN_VALUE), "exactly 2^31 ahead is stale");
        assertTrue(tracker.tryAccept("a", Integer.MAX_VALUE), "2^31 - 1 ahead is newer");
    }

    @Test
    void isNewerMatchesSerialArithmetic() {
        assertTrue(SequenceTracker.isNewer(2, 1));
        assertFalse(SequenceTracker.isNewer(1, 1));
        assertFalse(SequenceTracker.isNewer(1, 2));
        assertTrue(SequenceTracker.isNewer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        assertFalse(SequenceTracker.isNewer(Integer.MAX_VALUE, Integer.MIN_VALUE));
        assertTrue(SequenceTracker.isNewer(0, -1));
    }

    @Test
    void sendersAreIndependent() {
        assertTrue(tracker.tryAccept("a", 10));
        assertTrue(tracker.tryAccept("b", 1));
        assertFalse(tracker.tryAccept("a", 1));
        assertTrue(tracker.tryAccept("b", 2));
        assertEquals(2, tracker.size());
    }

    @Test
    void forgetLetsAReconnectingClientStartAgain() {
        assertTrue(tracker.tryAccept("a", 50));
        tracker.forget("a");
        assertEquals(OptionalInt.empty(), tracker.lastAccepted("a"));
        assertTrue(tracker.tryAccept("a", 1));
    }

    @Test
    void clearForgetsEverySender() {
        tracker.tryAccept("a", 3);
        tracker.tryAccept("b", 3);
        tracker.clear();
        assertEquals(0, tracker.size());
        assertTrue(tracker.tryAccept("a", 1));
        assertTrue(tracker.tryAccept("b", 1));
    }
}
