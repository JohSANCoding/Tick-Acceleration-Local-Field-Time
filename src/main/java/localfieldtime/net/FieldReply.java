package localfieldtime.net;

import java.util.Objects;
import localfieldtime.field.EffectiveTick;

/**
 * Server to requester: the outcome of one {@link FieldRequest}, as a value with its wire encoding. It reports the
 * requester's field as it is after the request, whatever the outcome, and the effective tick: the first server tick
 * whose index includes that state ({@link localfieldtime.field.FieldManager#effectiveTick}; unsigned, 0 to
 * {@link EffectiveTick#MAX}). Wire: int sequence, byte active (0 or 1), VarInt rate (0 when inactive), VarLong
 * effective tick, VarInt {@link RejectionReason} id.
 *
 * @param sequence     the sequence number of the request this answers
 * @param rateQuarters the active field's rate in quarter-steps, or 0 when not active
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
