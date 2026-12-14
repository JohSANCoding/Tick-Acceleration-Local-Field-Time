package localfieldtime.client.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import localfieldtime.client.ClientFieldState;
import localfieldtime.client.text.EnUs;
import localfieldtime.client.text.Message;
import localfieldtime.net.FieldReply;
import localfieldtime.net.FieldStates;
import localfieldtime.net.RejectionReason;
import localfieldtime.net.ServerSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FieldControlsTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final UUID ME = new UUID(0, 5);
    private static final List<Integer> DEFAULT_RATES = List.of(1, 2, 8, 16, 32);

    record Sent(boolean on, int rate, int sequence) {
    }

    private final ClientFieldState state = new ClientFieldState();
    private final List<Sent> sent = new ArrayList<>();
    private final List<Message> shown = new ArrayList<>();
    private boolean connected = true;
    private int selected = 16;
    private int saves;

    private final FieldControls controls = new FieldControls(state,
            (on, rate) -> {
                if (!connected) {
                    return OptionalInt.empty();
                }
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
                    saves++;
                }
            },
            shown::add);

    @BeforeEach
    void login() {
        state.onLogin(ME, OVERWORLD);
        settings(DEFAULT_RATES);
    }

    private void settings(List<Integer> rates) {
        state.onSettings(new ServerSettings(8, rates));
    }

    private Sent last() {
        return sent.get(sent.size() - 1);
    }

    /** The server answers request {@code s}, leaving the field as {@code active}/{@code rate}. */
    private void reply(Sent s, boolean active, int rate, RejectionReason reason) {
        state.onReply(new FieldReply(s.sequence(), active, active ? rate : 0, 100, reason));
    }

    private void accept(Sent s) {
        reply(s, s.on(), s.rate(), RejectionReason.NONE);
    }

    private String lastShown() {
        return EnUs.render(shown.get(shown.size() - 1));
    }

    // ---- toggle ----

    @Test
    void toggleOffSendsOnWithSelectedPreset() {
        controls.toggle();
        assertEquals(List.of(new Sent(true, 16, 1)), sent);
        assertTrue(controls.believedActive());
        assertEquals(16, controls.believedRate());
    }

    @Test
    void toggleOnSendsOff() {
        controls.toggle();
        accept(last());
        assertTrue(state.isOwnFieldActive());
        controls.toggle();
        assertEquals(new Sent(false, 0, 2), last());
    }

    @Test
    void rapidTogglesAlternateFromTheRequestedState() {
        controls.toggle(); // on, pending
        controls.toggle(); // decided from "on requested": off
        controls.toggle(); // decided from "off requested": on
        assertEquals(List.of(new Sent(true, 16, 1), new Sent(false, 0, 2), new Sent(true, 16, 3)), sent);
        assertTrue(shown.isEmpty());
    }

    @Test
    void rapidTogglesWhileEarlierRepliesArrive() {
        controls.toggle(); // seq 1: on
        controls.toggle(); // seq 2: off
        accept(sent.get(0)); // reply to 1 says on, but 2 is still awaited
        assertTrue(state.isOwnFieldActive());
        assertFalse(controls.believedActive());
        controls.toggle(); // decided from "off requested": on
        assertEquals(new Sent(true, 16, 3), last());
        accept(sent.get(1)); // reply to 2: off (3 still awaited)
        accept(sent.get(2)); // reply to 3: on
        assertFalse(state.isAwaitingReply());
        assertTrue(controls.believedActive());
        controls.toggle();
        assertEquals(new Sent(false, 0, 4), last());
    }

    @Test
    void afterReplyTheServerStateIsUsedAgain() {
        controls.toggle(); // asks for on
        reply(last(), false, 0, RejectionReason.NOT_AUTHORISED); // server says no
        assertFalse(controls.believedActive());
        controls.toggle(); // asks for on again, not off
        assertEquals(new Sent(true, 16, 2), last());
    }

    @Test
    void fieldDroppedByServerIsSeenOnNextToggle() {
        controls.toggle();
        accept(last());
        // The server drops the field (for example death) and sends the field list without it.
        state.onFieldStates(new FieldStates(OVERWORLD, List.of()));
        assertFalse(controls.believedActive());
        controls.toggle();
        assertEquals(new Sent(true, 16, 2), last());
    }

    @Test
    void toggleOnWithEmptyUsableListOnlyShowsAMessage() {
        settings(List.of());
        controls.toggle();
        assertTrue(sent.isEmpty());
        assertEquals("No speed presets are usable on this server", lastShown());
    }

    @Test
    void toggleOnWithSelectionNotUsableOnlyShowsAMessage() {
        settings(List.of(1, 2, 8));
        selected = 16;
        controls.toggle();
        assertTrue(sent.isEmpty());
        assertEquals("4× is not usable on this server; press the cycle key to choose another preset", lastShown());
    }

    @Test
    void offIsAlwaysSentEvenWithEmptyListOrUnusableSelection() {
        controls.toggle();
        accept(last());
        settings(List.of()); // config reload empties the list; the server keeps the field until its next snapshot
        selected = 3;
        controls.toggle();
        assertEquals(new Sent(false, 0, 2), last());
    }

    @Test
    void toggleBeforeSettingsShowsUnavailable() {
        ClientFieldState fresh = new ClientFieldState();
        fresh.onLogin(ME, OVERWORLD);
        List<Message> msgs = new ArrayList<>();
        FieldControls c = new FieldControls(fresh, (on, rate) -> {
            throw new AssertionError("must not send");
        }, new FieldControls.PresetStore() {
            @Override
            public int selectedQuarters() {
                return 16;
            }

            @Override
            public void setSelectedQuarters(int quarters) {
                throw new AssertionError("must not change the selection");
            }
        }, msgs::add);
        c.toggle();
        c.cycle();
        assertEquals(List.of(Message.of(FieldControls.UNAVAILABLE), Message.of(FieldControls.UNAVAILABLE)), msgs);
        assertEquals("Local Field Time is not available on this server", EnUs.render(msgs.get(0)));
    }

    @Test
    void unsendableRequestShowsUnavailableAndLeavesNoPending() {
        connected = false;
        controls.toggle();
        assertTrue(sent.isEmpty());
        assertEquals("Local Field Time is not available on this server", lastShown());
        assertFalse(controls.believedActive());
    }

    // ---- cycle ----

    @Test
    void cycleWhileOffOnlyChangesTheSelection() {
        controls.cycle();
        assertEquals(32, selected);
        assertEquals(1, saves);
        assertTrue(sent.isEmpty());
        assertEquals("Preset: FAST 8×", lastShown());
    }

    @Test
    void cycleWrapsAround() {
        selected = 32;
        controls.cycle();
        assertEquals(1, selected);
        assertEquals("Preset: SLOW ¼×", lastShown());
        controls.cycle();
        assertEquals(2, selected);
        assertEquals("Preset: SLOW ½×", lastShown());
        controls.cycle();
        assertEquals(8, selected);
        controls.cycle();
        assertEquals(16, selected);
        controls.cycle();
        assertEquals(32, selected);
        assertEquals(5, saves);
    }

    @Test
    void cycleFollowsTheServersOrder() {
        settings(List.of(32, 2, 16));
        selected = 32;
        controls.cycle();
        assertEquals(2, selected);
        controls.cycle();
        assertEquals(16, selected);
        controls.cycle();
        assertEquals(32, selected);
    }

    @Test
    void cycleFromSelectionNotInListGoesToFirst() {
        settings(List.of(2, 8));
        selected = 16;
        controls.cycle();
        assertEquals(2, selected);
    }

    @Test
    void cycleWithEmptyListDoesNothingButAMessage() {
        settings(List.of());
        controls.cycle();
        assertEquals(16, selected);
        assertEquals(0, saves);
        assertTrue(sent.isEmpty());
        assertEquals("No speed presets are usable on this server", lastShown());
    }

    @Test
    void cycleWithSingleEntryStaysOnIt() {
        settings(List.of(8));
        selected = 8;
        controls.cycle();
        assertEquals(8, selected);
        assertEquals(0, saves, "an unchanged selection is not written to the config");
        assertEquals("Preset: FAST 2×", lastShown());
        assertEquals(1, shown.size());
    }

    @Test
    void cycleWithSingleEntryNotYetSelectedWritesIt() {
        settings(List.of(8));
        selected = 16;
        controls.cycle();
        assertEquals(8, selected);
        assertEquals(1, saves);
        controls.cycle();
        assertEquals(1, saves);
        assertEquals(2, shown.size());
    }

    @Test
    void cycleWhileOnAlsoRequestsTheNewRate() {
        controls.toggle();
        accept(last());
        controls.cycle();
        assertEquals(32, selected);
        assertEquals(new Sent(true, 32, 2), last());
        assertEquals("Preset: FAST 8×", lastShown());
    }

    @Test
    void cycleWhilePendingOnRequestsTheNewRate() {
        controls.toggle(); // on 4x pending
        controls.cycle(); // believed on: ask for 8x
        assertEquals(List.of(new Sent(true, 16, 1), new Sent(true, 32, 2)), sent);
    }

    @Test
    void cycleWhilePendingOffOnlyChangesSelection() {
        controls.toggle();
        accept(last());
        controls.toggle(); // off pending
        controls.cycle();
        assertEquals(32, selected);
        assertEquals(2, sent.size());
    }

    @Test
    void cycleWhileOnToTheRateAlreadyInEffectSendsNothing() {
        settings(List.of(16));
        controls.toggle();
        accept(last());
        controls.cycle();
        assertEquals(1, sent.size());
        assertEquals(0, saves);
        assertEquals("Preset: FAST 4×", lastShown());
    }

    @Test
    void cycleWhileOnCountsFromTheRateTheServerReports() {
        controls.cycle(); // selected 32
        controls.toggle();
        accept(last()); // on at 8x
        // The server slowed the field to 4x on its own (overload protection); the selection is still 8x.
        state.onFieldStates(new FieldStates(OVERWORLD, List.of(new FieldStates.Entry(ME, 1, 16, 8))));
        assertEquals(16, controls.believedRate());
        controls.cycleBack(); // from 4x back to 2x, not from 8x
        assertEquals(8, selected);
        assertEquals(new Sent(true, 8, 2), last());
        assertEquals("Preset: FAST 2×", lastShown());
    }

    @Test
    void cycleWhileOnBackToTheSelectionRequestsItWithoutAConfigWrite() {
        controls.cycle(); // selected 32
        controls.toggle();
        accept(last()); // on at 8x
        state.onFieldStates(new FieldStates(OVERWORLD, List.of(new FieldStates.Entry(ME, 1, 16, 8))));
        int savesBefore = saves;
        controls.cycle(); // from 4x on to 8x, which is still the selection
        assertEquals(32, selected);
        assertEquals(savesBefore, saves);
        assertEquals(new Sent(true, 32, 2), last());
    }

    @Test
    void cycleWhileOnAtAnotherRateThanTheSingleSelectedPresetStillRequestsIt() {
        // The field runs at 8x (accepted earlier); the server now offers only 4x, which is already selected.
        controls.cycle(); // selected 32
        controls.toggle();
        accept(last()); // on at 8x
        settings(List.of(16));
        selected = 16;
        int savesBefore = saves;
        controls.cycle();
        assertEquals(savesBefore, saves);
        assertEquals(new Sent(true, 16, 2), last());
    }

    @Test
    void nextHelper() {
        assertEquals(2, FieldControls.next(List.of(1, 2, 3), 1));
        assertEquals(1, FieldControls.next(List.of(1, 2, 3), 3));
        assertEquals(1, FieldControls.next(List.of(1, 2, 3), 99));
        assertEquals(7, FieldControls.next(List.of(7), 7));
    }

    // ---- cycle back ----

    @Test
    void previousHelper() {
        assertEquals(1, FieldControls.previous(List.of(1, 2, 3), 2));
        assertEquals(3, FieldControls.previous(List.of(1, 2, 3), 1));
        assertEquals(3, FieldControls.previous(List.of(1, 2, 3), 99));
        assertEquals(7, FieldControls.previous(List.of(7), 7));
        assertEquals(7, FieldControls.previous(List.of(7), 99));
    }

    @Test
    void cycleBackWhileOffOnlyChangesTheSelection() {
        controls.cycleBack();
        assertEquals(8, selected);
        assertEquals(1, saves);
        assertTrue(sent.isEmpty());
        assertEquals("Preset: FAST 2×", lastShown());
    }

    @Test
    void cycleBackWrapsFromFirstToLast() {
        selected = 1;
        controls.cycleBack();
        assertEquals(32, selected);
        assertEquals("Preset: FAST 8×", lastShown());
        controls.cycleBack();
        assertEquals(16, selected);
        controls.cycle();
        assertEquals(32, selected);
    }

    @Test
    void cycleBackFromSelectionNotInListGoesToLast() {
        settings(List.of(2, 8));
        selected = 16;
        controls.cycleBack();
        assertEquals(8, selected);
        assertEquals("Preset: FAST 2×", lastShown());
    }

    @Test
    void cycleBackWhileOnAlsoRequestsTheNewRate() {
        controls.toggle();
        accept(last());
        controls.cycleBack();
        assertEquals(8, selected);
        assertEquals(new Sent(true, 8, 2), last());
        assertEquals("Preset: FAST 2×", lastShown());
    }

    @Test
    void cycleBackWithSingleEntryStaysOnIt() {
        settings(List.of(8));
        selected = 8;
        controls.cycleBack();
        assertEquals(8, selected);
        assertEquals(0, saves, "an unchanged selection is not written to the config");
        assertEquals("Preset: FAST 2×", lastShown());
    }

    @Test
    void cycleBackWithEmptyListOrNoSettingsOnlyShowsAMessage() {
        settings(List.of());
        controls.cycleBack();
        assertEquals(16, selected);
        assertEquals(0, saves);
        assertTrue(sent.isEmpty());
        assertEquals("No speed presets are usable on this server", lastShown());
        state.onLogout();
        state.onLogin(ME, OVERWORLD);
        controls.cycleBack();
        assertEquals("Local Field Time is not available on this server", lastShown());
        assertEquals(0, saves);
    }

    // ---- replies ----

    @Test
    void rejectedReplyIsShownOnceAndStateFollowsTheServer() {
        controls.toggle();
        reply(last(), false, 0, RejectionReason.DIMENSION_FULL);
        controls.tick();
        assertEquals("Too many time fields are active in this dimension", lastShown());
        assertFalse(state.isOwnFieldActive());
        controls.tick();
        assertEquals(1, shown.size());
    }

    @Test
    void rejectedRateChangeKeepsOldRate() {
        controls.toggle();
        accept(last());
        controls.tick();
        controls.cycle(); // asks for 8x
        reply(last(), true, 16, RejectionReason.RATE_NOT_USABLE);
        controls.tick();
        assertEquals("That speed is not usable on this server", lastShown());
        assertEquals(16, state.ownRateQuarters());
        assertEquals(16, controls.believedRate());
    }

    @Test
    void acceptedReplyShowsNothing() {
        controls.toggle();
        accept(last());
        controls.tick();
        assertTrue(shown.isEmpty());
    }

    @Test
    void everyRejectionReasonHasATranslatedMessage() {
        for (RejectionReason reason : RejectionReason.values()) {
            if (reason.isRejection()) {
                String text = EnUs.render(FieldControls.rejectionMessage(reason));
                assertFalse(text.isBlank(), reason.name());
            }
        }
        assertEquals("You are not allowed to start a time field here",
                EnUs.render(FieldControls.rejectionMessage(RejectionReason.NOT_AUTHORISED)));
        assertEquals("Request ignored: a newer one was already handled",
                EnUs.render(FieldControls.rejectionMessage(RejectionReason.STALE)));
        assertThrows(IllegalArgumentException.class, () -> FieldControls.rejectionMessage(RejectionReason.NONE));
    }

    @Test
    void resetForgetsPendingAndSeenReply() {
        controls.toggle();
        reply(last(), false, 0, RejectionReason.NOT_AUTHORISED);
        controls.tick();
        state.onLogout();
        controls.reset();
        state.onLogin(ME, OVERWORLD);
        settings(DEFAULT_RATES);
        assertFalse(controls.believedActive());
        controls.toggle();
        assertEquals(new Sent(true, 16, 1), last());
    }
}
