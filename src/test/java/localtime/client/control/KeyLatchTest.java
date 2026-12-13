package localtime.client.control;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class KeyLatchTest {
    private final KeyLatch latch = new KeyLatch();

    @Test
    void pressActsOnce() {
        assertTrue(latch.poll(1, true));
    }

    @Test
    void heldKeyWithRepeatClicksDoesNotRepeat() {
        assertTrue(latch.poll(1, true));
        for (int tick = 0; tick < 100; tick++) {
            assertFalse(latch.poll(tick % 3 == 0 ? 2 : 1, true)); // GLFW repeats arrive as clicks
        }
        assertFalse(latch.poll(0, false)); // released
        assertTrue(latch.poll(1, true)); // next press acts
    }

    @Test
    void tapWithinOneTickActsAndRearms() {
        assertTrue(latch.poll(1, false));
        assertTrue(latch.poll(1, false));
    }

    @Test
    void manyClicksInOneTickActOnce() {
        assertTrue(latch.poll(5, true));
        assertFalse(latch.poll(0, true));
    }

    @Test
    void noClicksNoAction() {
        assertFalse(latch.poll(0, false));
        assertFalse(latch.poll(0, true));
    }

    @Test
    void suppressedThenKeyStillHeldDoesNotFire() {
        latch.suppress(); // screen open
        assertFalse(latch.poll(1, true)); // screen closed while held: repeats must not fire
        assertFalse(latch.poll(1, true));
        assertFalse(latch.poll(0, false));
        assertTrue(latch.poll(1, true));
    }

    @Test
    void suppressedThenReleasedRearms() {
        latch.suppress();
        assertFalse(latch.isArmed());
        assertFalse(latch.poll(0, false));
        assertTrue(latch.isArmed());
        assertTrue(latch.poll(1, true));
    }
}
