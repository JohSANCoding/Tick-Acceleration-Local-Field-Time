package localfieldtime.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import localfieldtime.field.Field;
import localfieldtime.net.FieldReply;
import localfieldtime.net.FieldStates;
import localfieldtime.net.RejectionReason;
import localfieldtime.net.ServerSettings;
import org.junit.jupiter.api.Test;

class ClientFieldStateTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final UUID ME = new UUID(0, 5);
    private static final UUID OTHER = new UUID(0, 9);
    private static final ServerSettings DEFAULTS = new ServerSettings(8, List.of(1, 2, 8, 16, 32));

    private final ClientFieldState state = new ClientFieldState();

    private static FieldStates fields(String dimension, FieldStates.Entry... entries) {
        return new FieldStates(dimension, List.of(entries));
    }

    private static FieldStates.Entry entry(UUID owner, int entityId, int rate) {
        return new FieldStates.Entry(owner, entityId, rate, 8);
    }

    private static ClientFieldState.CentreLookup at(Map<Integer, ClientFieldState.Position> positions) {
        return e -> positions.get(e.entityId());
    }

    @Test
    void initialStateIsEmpty() {
        assertFalse(state.hasSettings());
        assertEquals(List.of(), state.usableRates());
        assertEquals(0, state.radius());
        assertFalse(state.hasFields());
        assertEquals(List.of(), state.fields());
        assertFalse(state.isOwnFieldActive());
        assertEquals(0, state.ownRateQuarters());
        assertNull(state.lastReply());
        assertNull(state.dimension());
        assertEquals(0, state.lastSequence());
        assertFalse(state.isAwaitingReply());
    }

    @Test
    void settingsArrive() {
        state.onLogin(ME, OVERWORLD);
        state.onSettings(DEFAULTS);
        assertTrue(state.hasSettings());
        assertEquals(8, state.radius());
        assertEquals(List.of(1, 2, 8, 16, 32), state.usableRates());
        state.onSettings(new ServerSettings(4, List.of()));
        assertEquals(4, state.radius());
        assertEquals(List.of(), state.usableRates(), "an empty usable list is kept as empty");
        assertTrue(state.hasSettings());
    }

    @Test
    void fieldsArriveAndSetTheOwnState() {
        state.onLogin(ME, OVERWORLD);
        assertTrue(state.onFieldStates(fields(OVERWORLD, entry(OTHER, 2, 32))));
        assertTrue(state.hasFields());
        assertFalse(state.isOwnFieldActive());
        assertTrue(state.onFieldStates(fields(OVERWORLD, entry(OTHER, 2, 32), entry(ME, 1, 16))));
        assertTrue(state.isOwnFieldActive());
        assertEquals(16, state.ownRateQuarters());
        assertEquals(2, state.fields().size());
        assertTrue(state.onFieldStates(fields(OVERWORLD)));
        assertFalse(state.isOwnFieldActive(), "a server-initiated drop clears the own field");
        assertEquals(0, state.ownRateQuarters());
    }

    @Test
    void fieldsForAnotherDimensionAreIgnored() {
        state.onLogin(ME, OVERWORLD);
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16)));
        assertFalse(state.onFieldStates(fields(NETHER)));
        assertTrue(state.isOwnFieldActive());
        assertEquals(1, state.fields().size());
    }

    @Test
    void fieldsBeforeLoginAdoptTheirDimension() {
        assertTrue(state.onFieldStates(fields(NETHER, entry(OTHER, 2, 8))));
        assertEquals(NETHER, state.dimension());
        assertEquals(1, state.fields().size());
    }

    @Test
    void replyArrives() {
        state.onLogin(ME, OVERWORLD);
        int seq = state.nextSequence();
        assertTrue(state.isAwaitingReply());
        FieldReply reply = new FieldReply(seq, true, 16, 101, RejectionReason.NONE);
        state.onReply(reply);
        assertSame(reply, state.lastReply());
        assertFalse(state.isAwaitingReply());
        assertTrue(state.isOwnFieldActive());
        assertEquals(16, state.ownRateQuarters());

        int seq2 = state.nextSequence();
        state.onReply(new FieldReply(seq2, true, 16, 102, RejectionReason.RATE_NOT_USABLE));
        assertTrue(state.isOwnFieldActive(), "a rejected rate change reports the unchanged field");
        assertEquals(16, state.ownRateQuarters());

        state.onReply(new FieldReply(state.nextSequence(), false, 0, 103, RejectionReason.NONE));
        assertFalse(state.isOwnFieldActive());
        assertEquals(0, state.ownRateQuarters());
    }

    @Test
    void laterMessageWinsBetweenReplyAndFieldList() {
        state.onLogin(ME, OVERWORLD);
        state.onReply(new FieldReply(state.nextSequence(), true, 16, 5, RejectionReason.NONE));
        state.onFieldStates(fields(OVERWORLD)); // e.g. dropped at the next snapshot (authority revoked)
        assertFalse(state.isOwnFieldActive());
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 8)));
        assertEquals(8, state.ownRateQuarters());
    }

    @Test
    void sequenceStartsAtOneAndCountsUp() {
        assertEquals(1, state.nextSequence());
        assertEquals(2, state.nextSequence());
        assertEquals(2, state.lastSequence());
    }

    @Test
    void sequenceWrapsFromMaxToMinAndStaysNewer() {
        state.seedSequenceForTest(Integer.MAX_VALUE - 1);
        int a = state.nextSequence();
        int b = state.nextSequence();
        int c = state.nextSequence();
        assertEquals(Integer.MAX_VALUE, a);
        assertEquals(Integer.MIN_VALUE, b);
        assertEquals(Integer.MIN_VALUE + 1, c);
        localfieldtime.net.SequenceTracker<String> server = new localfieldtime.net.SequenceTracker<>();
        assertTrue(server.tryAccept("me", a));
        assertTrue(server.tryAccept("me", b), "the server accepts the wrapped number as newer");
        assertTrue(server.tryAccept("me", c));
    }

    @Test
    void dimensionChangeClearsFieldsButKeepsSettingsReplyAndSequence() {
        state.onLogin(ME, OVERWORLD);
        state.onSettings(DEFAULTS);
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16)));
        FieldReply reply = new FieldReply(state.nextSequence(), true, 16, 5, RejectionReason.NONE);
        state.onReply(reply);

        state.onDimension(NETHER);
        assertEquals(NETHER, state.dimension());
        assertFalse(state.hasFields());
        assertEquals(List.of(), state.fields());
        assertFalse(state.isOwnFieldActive());
        assertEquals(0, state.ownRateQuarters());
        assertTrue(state.hasSettings());
        assertSame(reply, state.lastReply());
        assertEquals(2, state.nextSequence(), "the sequence continues across a dimension change");

        assertFalse(state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16))), "late message for the old dimension");
        assertFalse(state.hasFields());
        assertTrue(state.onFieldStates(fields(NETHER, entry(OTHER, 2, 32))));
        assertTrue(state.hasFields());
    }

    @Test
    void sameDimensionKeepsFields() {
        state.onLogin(ME, OVERWORLD);
        state.onFieldStates(fields(OVERWORLD, entry(OTHER, 2, 32)));
        state.onDimension(OVERWORLD);
        assertTrue(state.hasFields());
        assertEquals(1, state.fields().size());
    }

    @Test
    void logoutForgetsEverything() {
        state.onLogin(ME, OVERWORLD);
        state.onSettings(DEFAULTS);
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16)));
        state.nextSequence();
        state.onReply(new FieldReply(1, true, 16, 5, RejectionReason.NONE));
        state.onLogout();
        assertFalse(state.hasSettings());
        assertFalse(state.hasFields());
        assertFalse(state.isOwnFieldActive());
        assertNull(state.lastReply());
        assertNull(state.dimension());
        assertEquals(0, state.lastSequence());
        assertEquals(1, state.nextSequence(), "a new session starts at 1 again");
    }

    @Test
    void loginClearsAPreviousSession() {
        state.onLogin(ME, OVERWORLD);
        state.onSettings(DEFAULTS);
        state.nextSequence();
        state.onLogin(ME, NETHER);
        assertFalse(state.hasSettings());
        assertEquals(NETHER, state.dimension());
        assertEquals(1, state.nextSequence());
    }

    @Test
    void effectiveRateUsesTheServersOverlapRule() {
        state.onLogin(ME, OVERWORLD);
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16), entry(OTHER, 2, 1)));
        Map<Integer, ClientFieldState.Position> positions = Map.of(
                1, new ClientFieldState.Position(0, 64, 0),
                2, new ClientFieldState.Position(6, 64, 0));
        // Nearer to OTHER's centre: OTHER's field wins.
        assertEquals(1, state.effectiveRateAt(4, 64, 0, at(positions)));
        assertEquals(OTHER, state.effectiveFieldAt(4, 64, 0, at(positions)).owner());
        // Nearer to mine.
        assertEquals(16, state.effectiveRateAt(1, 64, 0, at(positions)));
        // Exactly between: equal distances, lower UUID wins (ME = (0,5) < OTHER = (0,9)).
        assertEquals(ME, state.effectiveFieldAt(3, 64, 0, at(positions)).owner());
        // Outside both: normal speed.
        assertEquals(4, state.effectiveRateAt(100, 64, 0, at(positions)));
        assertNull(state.effectiveFieldAt(100, 64, 0, at(positions)));
    }

    @Test
    void untrackedOrNonFiniteOwnersAreLeftOut() {
        state.onLogin(ME, OVERWORLD);
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16), entry(OTHER, 2, 32)));
        Map<Integer, ClientFieldState.Position> onlyOther = Map.of(2, new ClientFieldState.Position(0, 64, 0));
        assertEquals(32, state.effectiveRateAt(0, 64, 0, at(onlyOther)));
        Map<Integer, ClientFieldState.Position> nan = Map.of(
                1, new ClientFieldState.Position(Double.NaN, 64, 0),
                2, new ClientFieldState.Position(0, 64, 0));
        assertEquals(1, state.index(at(nan)).size());
        assertEquals(4, state.effectiveRateAt(0, 64, 0, at(Map.of())));
    }

    @Test
    void singlePointScanAgreesWithTheIndex() {
        state.onLogin(ME, OVERWORLD);
        UUID negative = new UUID(-1L, 0L); // lower than ME under the signed UUID order
        state.onFieldStates(fields(OVERWORLD, entry(ME, 1, 16), entry(OTHER, 2, 1),
                new FieldStates.Entry(negative, 3, 32, 32)));
        // ME covers -8..8, OTHER -14..2, negative -20..44 (radius 32).
        Map<Integer, ClientFieldState.Position> positions = Map.of(
                1, new ClientFieldState.Position(0, 64, 0),
                2, new ClientFieldState.Position(-6, 64, 0),
                3, new ClientFieldState.Position(12, 64, 0));
        localfieldtime.field.FieldIndex index = state.index(at(positions));
        double[] edges = {-20, -14, -8, -3, 2, 6, 8, 44};
        for (double edge : edges) {
            for (double x : new double[] {edge, Math.nextDown(edge), Math.nextUp(edge)}) {
                assertEquals(index.resolve(x, 64, 0), state.effectiveFieldAt(x, 64, 0, at(positions)), "at x = " + x);
            }
        }
        assertNull(state.effectiveFieldAt(Math.nextUp(44.0), 64, 0, at(positions)), "just outside every field");
        assertEquals(ME, state.effectiveFieldAt(-3, 64, 0, at(positions)).owner(), "tie ME/OTHER: lower UUID");
        assertEquals(negative, state.effectiveFieldAt(6, 64, 0, at(positions)).owner(),
                "tie ME/negative: the signed UUID order puts negative first");
    }

    @Test
    void sessionIdentityMustBeTheSameCurrentConnection() {
        Object current = new Object();
        Object previous = new Object();
        assertTrue(ClientFieldState.isCurrentSession(current, current));
        assertFalse(ClientFieldState.isCurrentSession(previous, current), "a callback from an earlier session");
        assertFalse(ClientFieldState.isCurrentSession(previous, null), "after logout there is no current connection");
        assertFalse(ClientFieldState.isCurrentSession(null, null));
        assertFalse(ClientFieldState.isCurrentSession(null, current));
    }

    @Test
    void sequenceZeroAfterMinusOneIsAwaitedLikeAnyOther() {
        state.onLogin(ME, OVERWORLD);
        state.seedSequenceForTest(-1);
        assertFalse(state.isAwaitingReply());
        int seq = state.nextSequence();
        assertEquals(0, seq);
        assertTrue(state.isAwaitingReply(), "sequence 0 was sent and its reply has not arrived");
        state.onReply(new FieldReply(-1, false, 0, 7, RejectionReason.NONE));
        assertTrue(state.isAwaitingReply(), "a reply to an older request does not end the wait");
        state.onReply(new FieldReply(0, true, 16, 8, RejectionReason.NONE));
        assertFalse(state.isAwaitingReply(), "the reply for 0 arrived");
        state.nextSequence();
        assertTrue(state.isAwaitingReply());
        state.onLogout();
        assertFalse(state.isAwaitingReply(), "logout forgets the outstanding request");
    }

    @Test
    void anOlderReplyArrivingLateDoesNotOverwriteTheOwnState() {
        state.onLogin(ME, OVERWORLD);
        int on = state.nextSequence(); // 1: on at 4x
        int off = state.nextSequence(); // 2: off
        FieldReply offReply = new FieldReply(off, false, 0, 11, RejectionReason.NONE);
        state.onReply(offReply);
        state.onReply(new FieldReply(on, true, 16, 10, RejectionReason.NONE)); // arrives after reply 2
        assertFalse(state.isOwnFieldActive(), "the server has it off");
        assertEquals(0, state.ownRateQuarters());
        assertSame(offReply, state.lastReply(), "the late reply is not recorded either");
        assertFalse(state.isAwaitingReply());
    }

    @Test
    void repliesInOrderBothApplyWhileALaterRequestIsPending() {
        state.onLogin(ME, OVERWORLD);
        int on = state.nextSequence();
        int off = state.nextSequence();
        FieldReply onReply = new FieldReply(on, true, 16, 10, RejectionReason.NONE);
        state.onReply(onReply);
        assertTrue(state.isOwnFieldActive(), "a reply to an earlier request applies while 2 is pending");
        assertEquals(16, state.ownRateQuarters());
        assertSame(onReply, state.lastReply());
        assertTrue(state.isAwaitingReply());
        state.onReply(new FieldReply(off, false, 0, 11, RejectionReason.NONE));
        assertFalse(state.isOwnFieldActive());
        assertFalse(state.isAwaitingReply());
    }

    @Test
    void aDuplicateReplyChangesNothing() {
        state.onLogin(ME, OVERWORLD);
        int seq = state.nextSequence();
        FieldReply first = new FieldReply(seq, true, 16, 10, RejectionReason.NONE);
        state.onReply(first);
        state.onFieldStates(fields(OVERWORLD)); // the server dropped the field afterwards
        state.onReply(new FieldReply(seq, true, 16, 10, RejectionReason.NONE)); // the same reply again
        assertFalse(state.isOwnFieldActive(), "the duplicate does not bring the dropped field back");
        assertSame(first, state.lastReply());
    }

    @Test
    void replyOrderingSurvivesTheWrapOfTheCounter() {
        state.onLogin(ME, OVERWORLD);
        state.seedSequenceForTest(Integer.MAX_VALUE - 1);
        int a = state.nextSequence(); // MAX
        int b = state.nextSequence(); // MIN, newer than MAX
        state.onReply(new FieldReply(a, true, 16, 10, RejectionReason.NONE));
        state.onReply(new FieldReply(b, false, 0, 11, RejectionReason.NONE));
        assertFalse(state.isOwnFieldActive(), "MIN after MAX is newer and applies");
        state.onReply(new FieldReply(a, true, 16, 10, RejectionReason.NONE));
        assertFalse(state.isOwnFieldActive(), "MAX after MIN is older and is ignored");
        int c = state.nextSequence(); // MIN + 1
        state.onReply(new FieldReply(c, true, 32, 12, RejectionReason.NONE));
        assertTrue(state.isOwnFieldActive());
        assertEquals(32, state.ownRateQuarters());
    }

    @Test
    void aNewSessionAcceptsALowSequenceAgain() {
        state.onLogin(ME, OVERWORLD);
        state.seedSequenceForTest(40);
        state.onReply(new FieldReply(state.nextSequence(), true, 16, 10, RejectionReason.NONE)); // 41
        state.onLogout();
        state.onLogin(ME, OVERWORLD);
        state.onReply(new FieldReply(state.nextSequence(), true, 8, 1, RejectionReason.NONE)); // 1
        assertTrue(state.isOwnFieldActive());
        assertEquals(8, state.ownRateQuarters(), "1 is accepted in the new session although 41 was applied before");
        // A login without a logout in between resets as well.
        state.onReply(new FieldReply(state.nextSequence(), true, 32, 2, RejectionReason.NONE)); // 2
        state.onLogin(ME, NETHER);
        state.onReply(new FieldReply(state.nextSequence(), false, 0, 3, RejectionReason.NONE)); // 1
        assertFalse(state.isOwnFieldActive());
        assertFalse(state.isAwaitingReply());
    }

    @Test
    void effectiveRateWithNoFieldsIsNormal() {
        state.onLogin(ME, OVERWORLD);
        assertEquals(4, state.effectiveRateAt(0, 0, 0, e -> {
            throw new AssertionError("no lookup expected");
        }));
        Field none = state.effectiveFieldAt(0, 0, 0, e -> null);
        assertNull(none);
    }
}
