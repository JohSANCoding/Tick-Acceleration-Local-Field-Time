package localfieldtime.client.control;

import static localfieldtime.client.control.PressQueue.Action.CYCLE;
import static localfieldtime.client.control.PressQueue.Action.CYCLE_BACK;
import static localfieldtime.client.control.PressQueue.Action.TOGGLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import localfieldtime.client.ClientFieldState;
import localfieldtime.client.control.PressQueue.Action;
import localfieldtime.net.ServerSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Input traces as vanilla and NeoForge deliver them: for each physical event, the mapping it affected, the GLFW action
 * of {@code InputEvent.Key} / {@code InputEvent.MouseButton.Post}, and the clicks {@code KeyMapping.click} added for it
 * (none in a menu or for a debug chord). {@link #poll} is one {@code ClientTickEvent.Post}, dispatching into a real
 * {@link FieldControls}; no reply arrives unless a test says so.
 */
class PressQueueTest {
    private static final UUID ME = new UUID(0, 5);

    record Sent(boolean on, int rate, int sequence) {
    }

    private final PressQueue queue = new PressQueue();
    private final ClientFieldState state = new ClientFieldState();
    private final List<Sent> sent = new ArrayList<>();
    private final List<Action> dispatched = new ArrayList<>();
    private int selected = 16;

    private final FieldControls controls = new FieldControls(state,
            (on, rate) -> {
                int seq = state.nextSequence();
                sent.add(new Sent(on, rate, seq));
                return OptionalInt.of(seq);
            },
            new FieldControls.PresetStore() {
                @Override
                public int selectedQuarters() {
                    return selected;
                }

                @Override
                public void setSelectedQuarters(int quarters) {
                    selected = quarters;
                }
            },
            message -> { });

    @BeforeEach
    void login() {
        state.onLogin(ME, "minecraft:overworld");
        state.onSettings(new ServerSettings(8, List.of(1, 2, 8, 16, 32)));
    }

    private void press(Action a, int clicks) {
        queue.onInput(a, PressQueue.PRESS, clicks);
    }

    private void repeat(Action a, int clicks) {
        queue.onInput(a, PressQueue.REPEAT, clicks);
    }

    private void release(Action a) {
        queue.onInput(a, PressQueue.RELEASE, 0);
    }

    /** One client tick; {@code gameplay} false when a screen or overlay is open or there is no player. */
    private void poll(boolean gameplay) {
        queue.tick(gameplay, a -> {
            dispatched.add(a);
            switch (a) {
                case TOGGLE -> controls.toggle();
                case CYCLE -> controls.cycle();
                case CYCLE_BACK -> controls.cycleBack();
            }
        });
    }

    private void poll() {
        poll(true);
    }

    @Test
    void releaseAndNewPressBetweenTwoPollsDeliverOnThenOff() {
        press(TOGGLE, 1);
        poll(); // on
        for (int i = 0; i < 5; i++) { // held across several polls, auto-repeating
            repeat(TOGGLE, 1);
            poll();
        }
        // Released 10 ms after a poll and pressed again 30 ms after it: both before the next poll.
        release(TOGGLE);
        press(TOGGLE, 1);
        poll(); // off
        for (int i = 0; i < 5; i++) { // the second press is held too
            repeat(TOGGLE, 1);
            poll();
        }
        assertEquals(List.of(new Sent(true, 16, 1), new Sent(false, 0, 2)), sent);
        assertTrue(state.isAwaitingReply(), "no reply has arrived");
    }

    @Test
    void twoCompletePressesWithinOneTickAreTwoActions() {
        press(TOGGLE, 1);
        release(TOGGLE);
        press(TOGGLE, 1);
        release(TOGGLE);
        poll();
        assertEquals(List.of(new Sent(true, 16, 1), new Sent(false, 0, 2)), sent);
    }

    @Test
    void heldKeyWithRepeatsDeliversExactlyOneAction() {
        press(TOGGLE, 1);
        for (int i = 0; i < 3; i++) {
            repeat(TOGGLE, 1); // repeats within the first tick
        }
        poll();
        for (int tick = 0; tick < 100; tick++) {
            repeat(TOGGLE, 1);
            repeat(TOGGLE, 1);
            poll();
        }
        release(TOGGLE);
        poll();
        assertEquals(List.of(TOGGLE), dispatched);
        assertEquals(List.of(new Sent(true, 16, 1)), sent);
    }

    @Test
    void debugChordAndItsRepeatsDeliverNothingThenANormalPressDeliversOne() {
        // F3 held, G pressed: handleDebugKeys takes it (chunk borders); vanilla sets the mapping up and adds no click.
        press(TOGGLE, 0);
        repeat(TOGGLE, 0); // F3 still held: the repeats are debug keys too
        poll();
        // F3 released, G still held: its repeats now reach the mapping and add clicks.
        for (int tick = 0; tick < 20; tick++) {
            repeat(TOGGLE, 1);
            poll();
        }
        assertTrue(dispatched.isEmpty());
        assertTrue(sent.isEmpty());
        release(TOGGLE);
        poll();
        press(TOGGLE, 1); // a normal press after release
        poll();
        assertEquals(List.of(TOGGLE), dispatched);
        assertEquals(List.of(new Sent(true, 16, 1)), sent);
    }

    @Test
    void cycleThenToggleBetweenPollsWhileOffRequestsTheNewRate() {
        press(CYCLE, 1);
        release(CYCLE);
        press(TOGGLE, 1);
        poll();
        assertEquals(List.of(CYCLE, TOGGLE), dispatched);
        assertEquals(32, selected);
        assertEquals(List.of(new Sent(true, 32, 1)), sent);
    }

    @Test
    void toggleThenCycleBetweenPollsWhileOffRequestsTheOldRateThenTheNewOne() {
        press(TOGGLE, 1);
        press(CYCLE, 1);
        poll();
        assertEquals(List.of(TOGGLE, CYCLE), dispatched);
        assertEquals(List.of(new Sent(true, 16, 1), new Sent(true, 32, 2)), sent);
    }

    @Test
    void pressWhileAScreenIsOpenDeliversNothingAfterItCloses() {
        press(TOGGLE, 0); // screen open: vanilla adds no click
        repeat(TOGGLE, 0);
        poll(false);
        release(TOGGLE);
        poll(true); // screen closed
        assertTrue(dispatched.isEmpty());
    }

    @Test
    void keyHeldWhileAScreenClosesDoesNotFireFromItsRepeats() {
        press(TOGGLE, 0); // pressed in the screen
        poll(false);
        repeat(TOGGLE, 1); // screen closed, still held
        poll(true);
        assertTrue(dispatched.isEmpty());
    }

    @Test
    void pressQueuedThenScreenOpensBeforeTheTickIsDropped() {
        press(TOGGLE, 1);
        poll(false); // e.g. the inventory opened in the same frame
        assertEquals(0, queue.size());
        poll(true);
        assertTrue(dispatched.isEmpty());
    }

    @Test
    void mouseBoundMappingDeliversOnePerPress() {
        // Mouse buttons have only PRESS and RELEASE; MouseHandler.onPress clicks on a press outside screens.
        press(CYCLE, 1);
        release(CYCLE);
        poll();
        press(CYCLE, 1);
        release(CYCLE);
        press(CYCLE, 0); // a third press on a screen: no click
        release(CYCLE);
        poll();
        assertEquals(List.of(CYCLE, CYCLE), dispatched);
        assertEquals(1, selected);
    }

    @Test
    void ordersInterleavedPressesOfBothMappings() {
        press(TOGGLE, 1);
        press(CYCLE, 1);
        release(TOGGLE);
        press(TOGGLE, 1);
        poll();
        assertEquals(List.of(TOGGLE, CYCLE, TOGGLE), dispatched);
        assertEquals(List.of(new Sent(true, 16, 1), new Sent(true, 32, 2), new Sent(false, 0, 3)), sent);
    }

    @Test
    void shiftInTheEventsModifiersSelectsTheBackwardCycle() {
        assertEquals(CYCLE, PressQueue.cycleAction(0));
        assertEquals(CYCLE_BACK, PressQueue.cycleAction(PressQueue.MOD_SHIFT));
        assertEquals(CYCLE_BACK, PressQueue.cycleAction(PressQueue.MOD_SHIFT | 2 | 4)); // with Ctrl and Alt
        assertEquals(CYCLE, PressQueue.cycleAction(2 | 4 | 0x10)); // Ctrl, Alt, Caps Lock: no Shift
    }

    @Test
    void bothCycleDirectionsKeepTheirOrderWithinOneTick() {
        press(PressQueue.cycleAction(0), 1); // V: 4x -> 8x
        release(CYCLE);
        press(PressQueue.cycleAction(PressQueue.MOD_SHIFT), 1); // Shift+V: 8x -> 4x
        release(CYCLE);
        press(PressQueue.cycleAction(PressQueue.MOD_SHIFT), 1); // Shift+V: 4x -> 2x
        poll();
        assertEquals(List.of(CYCLE, CYCLE_BACK, CYCLE_BACK), dispatched);
        assertEquals(8, selected);
    }

    @Test
    void heldShiftCycleWithRepeatsDeliversExactlyOneAction() {
        press(CYCLE_BACK, 1);
        repeat(CYCLE_BACK, 1);
        repeat(CYCLE_BACK, 1);
        poll();
        repeat(CYCLE_BACK, 1);
        poll();
        assertEquals(List.of(CYCLE_BACK), dispatched);
        assertEquals(8, selected);
    }

    @Test
    void releaseAndPressWithoutClickAreNotActions() {
        assertFalse(queue.onInput(TOGGLE, PressQueue.RELEASE, 1));
        assertFalse(queue.onInput(TOGGLE, PressQueue.REPEAT, 3));
        assertFalse(queue.onInput(TOGGLE, PressQueue.PRESS, 0));
        assertTrue(queue.onInput(TOGGLE, PressQueue.PRESS, 2)); // several clicks of one event: still one press
        assertEquals(1, queue.size());
    }

    @Test
    void queueIsBoundedAndDropsFurtherPressesUntilTheTick() {
        for (int i = 0; i < PressQueue.CAPACITY; i++) {
            assertTrue(queue.onInput(CYCLE, PressQueue.PRESS, 1));
        }
        assertFalse(queue.onInput(TOGGLE, PressQueue.PRESS, 1));
        assertEquals(PressQueue.CAPACITY, queue.size());
        poll();
        assertEquals(PressQueue.CAPACITY, dispatched.size());
        assertFalse(dispatched.contains(TOGGLE));
        assertTrue(queue.onInput(TOGGLE, PressQueue.PRESS, 1)); // room again after the tick
    }

    @Test
    void clearDropsQueuedPresses() {
        press(TOGGLE, 1);
        queue.clear();
        poll();
        assertTrue(dispatched.isEmpty());
    }
}
