package localfieldtime.client.control;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import localfieldtime.client.ClientFieldState;
import localfieldtime.client.text.Message;
import localfieldtime.client.text.RateText;
import localfieldtime.net.FieldReply;
import localfieldtime.net.RejectionReason;

/**
 * What the toggle and cycle keys do; pure, so it is unit-tested. While a request awaits its reply, the next press is
 * decided from what that request asked for, so two quick toggles mean on then off; the HUD still shows only server
 * state. With no usable rates, toggling on and cycling only show a message; turning off is always sent.
 */
public final class FieldControls {
    /** Sends a field request; returns the sequence number sent, or empty if it could not be sent. */
    @FunctionalInterface
    public interface RequestSender {
        OptionalInt send(boolean on, int rateQuarters);
    }

    /** The locally remembered preset selection, in quarter-steps. */
    public interface PresetStore {
        int selectedQuarters();

        void setSelectedQuarters(int quarters);
    }

    /** Shows a brief message to the player. */
    @FunctionalInterface
    public interface Feedback {
        void show(Message message);
    }

    static final String UNAVAILABLE = "localfieldtime.message.unavailable";
    static final String NO_RATES = "localfieldtime.message.no_rates";
    static final String NOT_USABLE = "localfieldtime.message.not_usable";
    static final String SELECTED_FAST = "localfieldtime.message.selected.fast";
    static final String SELECTED_SLOW = "localfieldtime.message.selected.slow";

    private final ClientFieldState state;
    private final RequestSender sender;
    private final PresetStore store;
    private final Feedback feedback;

    private boolean hasPending;
    private int pendingSequence;
    private boolean pendingOn;
    private int pendingRate;
    private FieldReply lastSeenReply;

    public FieldControls(ClientFieldState state, RequestSender sender, PresetStore store, Feedback feedback) {
        this.state = Objects.requireNonNull(state, "state");
        this.sender = Objects.requireNonNull(sender, "sender");
        this.store = Objects.requireNonNull(store, "store");
        this.feedback = Objects.requireNonNull(feedback, "feedback");
    }

    /** G: turns the own field off if it is (believed) on, otherwise asks for the selected preset. */
    public void toggle() {
        if (believedActive()) {
            send(false, 0);
            return;
        }
        if (!state.hasSettings()) {
            feedback.show(Message.of(UNAVAILABLE));
            return;
        }
        List<Integer> usable = state.usableRates();
        if (usable.isEmpty()) {
            feedback.show(Message.of(NO_RATES));
            return;
        }
        int selected = store.selectedQuarters();
        if (!usable.contains(selected)) {
            feedback.show(Message.of(NOT_USABLE, RateText.multiplier(selected)));
            return;
        }
        send(true, selected);
    }

    /**
     * V: selects the next usable preset in the server's order, wrapping, counted from the selection or, while the own
     * field is (believed) on, from the rate it runs at; a rate not in the list goes to the first entry. Remembers it
     * (unless it is unchanged), shows it, and if the own field is on at another rate, asks for the new rate.
     */
    public void cycle() {
        cycle(true);
    }

    /**
     * Shift+V or the previous-preset key: as {@link #cycle()}, but the previous preset; a selection not in the list
     * goes to the last entry.
     */
    public void cycleBack() {
        cycle(false);
    }

    private void cycle(boolean forward) {
        if (!state.hasSettings()) {
            feedback.show(Message.of(UNAVAILABLE));
            return;
        }
        List<Integer> usable = state.usableRates();
        if (usable.isEmpty()) {
            feedback.show(Message.of(NO_RATES));
            return;
        }
        int selected = store.selectedQuarters();
        // While the own field is on, cycling moves on from the rate it runs at, which the server may have changed.
        int from = believedActive() ? believedRate() : selected;
        int next = forward ? next(usable, from) : previous(usable, from);
        if (next != selected) {
            // A result that is already the selection is not written to the config again.
            store.setSelectedQuarters(next);
        }
        feedback.show(Message.of(RateText.isFast(next) ? SELECTED_FAST : SELECTED_SLOW, RateText.multiplier(next)));
        if (believedActive() && believedRate() != next) {
            send(true, next);
        }
    }

    /** Once per frame: reports a newly arrived rejected reply to the player. */
    public void tick() {
        FieldReply reply = state.lastReply();
        if (reply != null && reply != lastSeenReply) {
            lastSeenReply = reply;
            if (reply.reason().isRejection()) {
                feedback.show(rejectionMessage(reply.reason()));
            }
        }
    }

    /** Forgets the pending request and the last seen reply (on login and logout). */
    public void reset() {
        hasPending = false;
        pendingSequence = 0;
        pendingOn = false;
        pendingRate = 0;
        lastSeenReply = null;
    }

    /** Whether the own field is on, as last requested while a request is pending, otherwise as the server says. */
    public boolean believedActive() {
        return isPending() ? pendingOn : state.isOwnFieldActive();
    }

    /** The own field's rate as last requested while a request is pending, otherwise as the server says; 0 if off. */
    public int believedRate() {
        return isPending() ? pendingRate : state.ownRateQuarters();
    }

    /** The entry after {@code selected} in {@code usable}, wrapping; the first entry if {@code selected} is absent. */
    static int next(List<Integer> usable, int selected) {
        int i = usable.indexOf(selected);
        return usable.get(i < 0 ? 0 : (i + 1) % usable.size());
    }

    /** The entry before {@code selected} in {@code usable}, wrapping; the last entry if {@code selected} is absent. */
    static int previous(List<Integer> usable, int selected) {
        int i = usable.indexOf(selected);
        int n = usable.size();
        return usable.get(i < 0 ? n - 1 : (i + n - 1) % n);
    }

    static Message rejectionMessage(RejectionReason reason) {
        return Message.of(switch (reason) {
            case NOT_AUTHORISED -> "localfieldtime.rejected.not_authorised";
            case RATE_NOT_USABLE -> "localfieldtime.rejected.rate_not_usable";
            case DIMENSION_FULL -> "localfieldtime.rejected.dimension_full";
            case STALE -> "localfieldtime.rejected.stale";
            case NOT_ALIVE -> "localfieldtime.rejected.not_alive";
            case NONE -> throw new IllegalArgumentException("not a rejection");
        });
    }

    private boolean isPending() {
        return hasPending && state.isAwaitingReply() && state.lastSequence() == pendingSequence;
    }

    private void send(boolean on, int rate) {
        OptionalInt sequence = sender.send(on, rate);
        if (sequence.isEmpty()) {
            feedback.show(Message.of(UNAVAILABLE));
            return;
        }
        hasPending = true;
        pendingSequence = sequence.getAsInt();
        pendingOn = on;
        pendingRate = on ? rate : 0;
    }
}
