package localtime.net;

import java.util.Objects;
import localtime.field.EffectiveTick;

/**
 * Server to client, to the requester only: the outcome of one {@link FieldRequest}. Pure value with its wire encoding.
 *
 * <p>{@code active} and {@code rateQuarters} report the requester's field as it is in the server's registry right
 * after the request was handled, whatever the outcome: a rejected request reports the unchanged state (for example
 * a rejected rate change of an active field reports the old rate).
 *
 * <p><b>Effective tick.</b> {@code effectiveTick} is the first server tick ({@code MinecraftServer.getTickCount()})
 * whose field index for the requester's dimension is built after the request was handled. If the request changed the
 * field (activation, rate change, deactivation), that is the first server tick at which the field index includes the
 * change; entities are stepped at the new rate from that tick on. If it changed nothing (rejection, or a request for
 * the state already in effect), the index of that tick reflects the reported state too, but may already have done so
 * earlier. Fields are indexed at the start of each level's tick, so a request handled between ticks, after tick
 * {@code T}, reports {@code T + 1}.
 *
 * <p>The server's tick counter is a signed int that wraps to negative values after {@link Integer#MAX_VALUE}. Ticks
 * here are that counter read as an <b>unsigned 32-bit</b> number, and {@code T + 1} is taken modulo {@code 2^32}, so
 * {@code effectiveTick} is always in 0 to {@link EffectiveTick#MAX} ({@code 2^32 - 1}); after {@code 2^32 - 1} comes 0
 * ({@link EffectiveTick#of}).
 *
 * <p><b>Wire format</b> (in order):
 * <ol>
 *   <li>{@code sequence}: int, four bytes big-endian; any value (echoes the request);</li>
 *   <li>{@code active}: one byte, 0 or 1;</li>
 *   <li>{@code rateQuarters}: VarInt; a field rate ({@link Protocol#isFieldRate}) when active, exactly 0 when not;</li>
 *   <li>{@code effectiveTick}: VarLong, 0 to {@code 2^32 - 1};</li>
 *   <li>{@code reason}: VarInt, a {@link RejectionReason} id (0 to 5).</li>
 * </ol>
 *
 * @param sequence      the sequence number of the request this answers
 * @param active        whether the requester's field is active after the request
 * @param rateQuarters  the active field's rate in quarter-steps, or 0 when not active
 * @param effectiveTick see above
 * @param reason        {@link RejectionReason#NONE} if the request was accepted, otherwise why it was rejected
 */
public record FieldReply(int sequence, boolean active, int rateQuarters, long effectiveTick, RejectionReason reason) {
    public FieldReply {
        Objects.requireNonNull(reason, "reason");
        if (active && !Protocol.isFieldRate(rateQuarters)) {
            throw new IllegalArgumentException("not a field rate: " + rateQuarters);
        }
        if (!active && rateQuarters != 0) {
            throw new IllegalArgumentException("an inactive field has rate 0, got " + rateQuarters);
        }
        if (!EffectiveTick.isValid(effectiveTick)) {
            throw new IllegalArgumentException("effective tick out of range 0 to 2^32 - 1: " + effectiveTick);
        }
    }

    public void write(WireWriter out) {
        out.writeInt(sequence);
        Wire.writeBoolean(out, active);
        out.writeVarInt(rateQuarters);
        out.writeVarLong(effectiveTick);
        out.writeVarInt(reason.id());
    }

    /** Reads and validates a reply. @throws WireException if it is malformed or out of bounds */
    public static FieldReply read(WireReader in) {
        int sequence = in.readInt();
        boolean active = Wire.readBoolean(in, "field reply state");
        int rate = in.readVarInt();
        long effectiveTick = in.readVarLong();
        int reasonId = in.readVarInt();
        RejectionReason reason = RejectionReason.byId(reasonId);
        if (reason == null) {
            throw new WireException("field reply: unknown reason id " + reasonId);
        }
        return Wire.build("field reply", () -> new FieldReply(sequence, active, rate, effectiveTick, reason));
    }
}
