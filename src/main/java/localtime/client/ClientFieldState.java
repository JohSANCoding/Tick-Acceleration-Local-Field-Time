package localtime.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.field.FieldOverlap;
import localtime.net.FieldReply;
import localtime.net.FieldStates;
import localtime.net.SequenceTracker;
import localtime.net.ServerSettings;
import localtime.rate.Rates;

/**
 * What the server has told this client: server settings, the fields of the current dimension, the local player's own
 * field, the last reply, and the counter for outgoing request sequence numbers. Pure: no Minecraft types, so it can
 * be tested on a plain JVM. The game's instance lives in {@link ClientFields}.
 *
 * <p><b>Transitions.</b>
 * <ul>
 *   <li>{@link #onLogin}: records the local player and dimension; everything else starts empty.</li>
 *   <li>{@link #onSettings}: replaces the settings.</li>
 *   <li>{@link #onFieldStates}: replaces the field list if the message is for the current dimension (ignored
 *       otherwise), and sets the own-field state from it. Field lists ({@code FieldStates}) carry no sequence number
 *       and rely on the connection's ordered delivery.</li>
 *   <li>{@link #onReply}: records the reply and sets the own-field state from it, unless a reply with the same or a
 *       newer sequence number was already applied this session (D27 ordering); such a reply changes nothing.</li>
 *   <li>{@link #onDimension}: on a change of dimension, forgets the field list and the own-field state until the
 *       server sends the new dimension's state. Settings, the last reply and the sequence counter are kept: they
 *       belong to the connection, not the dimension.</li>
 *   <li>{@link #onLogout}: forgets everything, including the sequence counter (the server forgets its side on
 *       disconnect, see {@code SequenceTracker}).</li>
 * </ul>
 * The own-field state follows the most recent of the last reply and the last field list for the current dimension.
 * Both come over the same ordered connection and each describes the server's state when it was sent, so the later
 * one is the newer.
 *
 * <p>Methods are synchronized, so reading from a render or tick callback while a payload is applied is safe, but the
 * intended use is the client main thread.
 */
public final class ClientFieldState {
    /** A centre position: the feet of the owner's root vehicle. */
    public record Position(double x, double y, double z) {
    }

    /** Finds the centre of a field from the owner entity the client tracks. */
    @FunctionalInterface
    public interface CentreLookup {
        /**
         * The feet position of the root vehicle of the entity with {@code entry.entityId()}, if the client tracks
         * that entity and its UUID is {@code entry.owner()}; otherwise {@code null}.
         */
        Position centreOf(FieldStates.Entry entry);
    }

    private UUID localPlayer;
    private String dimension;

    private ServerSettings settings;

    private List<FieldStates.Entry> fields = List.of();
    private boolean fieldsKnown;

    private boolean ownActive;
    private int ownRateQuarters;

    private FieldReply lastReply;
    private int lastSequence;
    /** True from sending a request until the reply with its sequence arrives. Sequence 0 is valid (after -1). */
    private boolean awaitingReply;
    /** Whether a reply has been applied this session; if so, {@link #lastAppliedReplySequence} is its sequence. */
    private boolean replyApplied;
    private int lastAppliedReplySequence;

    /**
     * Whether a message that arrived on {@code payloadConnection} belongs to the client's current session, whose
     * connection is {@code currentConnection} ({@code null} when there is none): true only when both are the same
     * non-null object. Each login uses a new connection object, so a message queued in an earlier session fails this.
     */
    public static boolean isCurrentSession(Object payloadConnection, Object currentConnection) {
        return payloadConnection != null && payloadConnection == currentConnection;
    }

    /** Starts a session: the local player's UUID and the dimension the client is in. Clears everything else. */
    public synchronized void onLogin(UUID localPlayer, String dimension) {
        onLogout();
        this.localPlayer = Objects.requireNonNull(localPlayer, "localPlayer");
        this.dimension = Objects.requireNonNull(dimension, "dimension");
    }

    /** Ends the session: forgets everything, including the sequence counter. */
    public synchronized void onLogout() {
        localPlayer = null;
        dimension = null;
        settings = null;
        clearDimensionState();
        lastReply = null;
        lastSequence = 0;
        awaitingReply = false;
        replyApplied = false;
        lastAppliedReplySequence = 0;
    }

    /**
     * The client is now in {@code dimension}. If that differs from the current one, forgets the field list and the
     * own-field state until the server sends the new state.
     */
    public synchronized void onDimension(String dimension) {
        Objects.requireNonNull(dimension, "dimension");
        if (!dimension.equals(this.dimension)) {
            this.dimension = dimension;
            clearDimensionState();
        }
    }

    /** Records the local player's UUID if it was not known (for a message that arrives before the login event). */
    public synchronized void onLocalPlayer(UUID localPlayer) {
        if (this.localPlayer == null) {
            this.localPlayer = Objects.requireNonNull(localPlayer, "localPlayer");
        }
    }

    public synchronized void onSettings(ServerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Applies a field list. Ignored, returning false, if it is for another dimension than the current one; if no
     * dimension is known yet, its dimension becomes the current one.
     */
    public synchronized boolean onFieldStates(FieldStates states) {
        Objects.requireNonNull(states, "states");
        if (dimension == null) {
            dimension = states.dimension();
        } else if (!dimension.equals(states.dimension())) {
            return false;
        }
        fields = states.fields();
        fieldsKnown = true;
        FieldStates.Entry own = localPlayer == null ? null : states.fieldOf(localPlayer);
        ownActive = own != null;
        ownRateQuarters = own == null ? 0 : own.rateQuarters();
        return true;
    }

    /**
     * Applies a reply, unless its sequence is not newer than that of the newest reply already applied this session
     * ({@link SequenceTracker#isNewer}, D27); such a reply is ignored before anything changes. The first reply of a
     * session is always applied. A reply to an earlier request is still applied while a later request is pending.
     */
    public synchronized void onReply(FieldReply reply) {
        Objects.requireNonNull(reply, "reply");
        if (replyApplied && !SequenceTracker.isNewer(reply.sequence(), lastAppliedReplySequence)) {
            return;
        }
        replyApplied = true;
        lastAppliedReplySequence = reply.sequence();
        lastReply = reply;
        ownActive = reply.active();
        ownRateQuarters = reply.rateQuarters();
        if (reply.sequence() == lastSequence) {
            awaitingReply = false;
        }
    }

    /**
     * The sequence number for the next outgoing request: 1 for the first request of a session, then one more each
     * time, wrapping from {@link Integer#MAX_VALUE} to {@link Integer#MIN_VALUE} (see {@code SequenceTracker}). Marks
     * a reply as awaited ({@link #isAwaitingReply}).
     */
    public synchronized int nextSequence() {
        lastSequence++;
        awaitingReply = true;
        return lastSequence;
    }

    /**
     * Sets the counter as if {@code last} had been sent; whether a reply is awaited is left as it was. Unit tests only
     * (wrap-around).
     */
    synchronized void seedSequenceForTest(int last) {
        lastSequence = last;
    }

    /**
     * The sequence number of the last request sent this session, or 0 if none (0 is also a valid sequence after a
     * wrap through -1; use {@link #isAwaitingReply} to know whether a request is outstanding).
     */
    public synchronized int lastSequence() {
        return lastSequence;
    }

    /**
     * True when a request has been sent this session and the reply with its sequence (the last one sent) has not
     * arrived yet. Tracked explicitly, so it holds for every sequence number, 0 included.
     */
    public synchronized boolean isAwaitingReply() {
        return awaitingReply;
    }

    /** Whether the local player's own field is on. */
    public synchronized boolean isOwnFieldActive() {
        return ownActive;
    }

    /** The local player's own field's rate in quarter-steps, or 0 when it is off. */
    public synchronized int ownRateQuarters() {
        return ownRateQuarters;
    }

    /** Whether the server's settings have arrived this session. */
    public synchronized boolean hasSettings() {
        return settings != null;
    }

    /** The server's usable preset rates in quarter-steps, in order; empty until settings arrive, and possibly empty after. */
    public synchronized List<Integer> usableRates() {
        return settings == null ? List.of() : settings.usableRates();
    }

    /** The server's field radius in blocks, or 0 until settings arrive. */
    public synchronized int radius() {
        return settings == null ? 0 : settings.radius();
    }

    /** The current dimension's id, or {@code null} before login. */
    public synchronized String dimension() {
        return dimension;
    }

    /** Whether the field list of the current dimension has arrived. */
    public synchronized boolean hasFields() {
        return fieldsKnown;
    }

    /** The active fields of the current dimension as last sent; empty until they arrive. Immutable. */
    public synchronized List<FieldStates.Entry> fields() {
        return fields;
    }

    /** The last reply received this session, or {@code null}. */
    public synchronized FieldReply lastReply() {
        return lastReply;
    }

    /**
     * A field index of the current dimension's fields, centred where {@code lookup} finds their owners. A field whose
     * owner the client does not track, or whose centre is not finite, is left out: an owner beyond tracking range is
     * normally much farther away than a field's radius.
     */
    public FieldIndex index(CentreLookup lookup) {
        List<Field> located = located(lookup);
        return located.isEmpty() ? FieldIndex.EMPTY : FieldIndex.of(located);
    }

    /**
     * The field that governs the point ({@code x, y, z}) under the server's overlap rule (nearest centre, then lower
     * UUID), or {@code null}. Pass the feet position of the local player's root vehicle to get the field the local
     * player is in, which may be another player's.
     *
     * <p>For one point this scans the located fields directly ({@link FieldOverlap#nearestCovering}, the same rule
     * {@link FieldIndex#resolve} uses) instead of building an index; for many points against one snapshot, build
     * {@link #index} once.
     */
    public Field effectiveFieldAt(double x, double y, double z, CentreLookup lookup) {
        return FieldOverlap.nearestCovering(located(lookup), x, y, z);
    }

    /**
     * The current fields whose centres {@code lookup} finds and are finite (see {@link #index}), as last sent: the
     * local player's own entry included, as the list has it.
     */
    public List<Field> located(CentreLookup lookup) {
        List<FieldStates.Entry> snapshot;
        synchronized (this) {
            snapshot = fields;
        }
        if (snapshot.isEmpty()) {
            return List.of();
        }
        List<Field> located = new ArrayList<>(snapshot.size());
        for (FieldStates.Entry entry : snapshot) {
            Position p = lookup.centreOf(entry);
            if (p != null && Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z())) {
                located.add(new Field(entry.owner(), p.x(), p.y(), p.z(), entry.radius(), entry.rateQuarters()));
            }
        }
        return located;
    }

    /** The rate in quarter-steps at the point: the governing field's, or normal (4). */
    public int effectiveRateAt(double x, double y, double z, CentreLookup lookup) {
        Field f = effectiveFieldAt(x, y, z, lookup);
        return f == null ? Rates.NORMAL : f.rateQuarters();
    }

    private void clearDimensionState() {
        fields = List.of();
        fieldsKnown = false;
        ownActive = false;
        ownRateQuarters = 0;
    }
}
