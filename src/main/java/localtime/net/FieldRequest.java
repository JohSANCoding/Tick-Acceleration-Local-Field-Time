package localtime.net;

/**
 * Client to server: "turn my field on at this preset" or "turn my field off". Pure value with its wire encoding.
 *
 * <p>The request carries only the desired state, the preset and a sequence number. The sender is the connection's
 * player, and the centre and radius are the server's: none of them is ever read from a request.
 *
 * <p><b>Preset identifier.</b> The preset is identified by its rate in quarter-steps (4x = 16), not by its position in
 * the server's list of usable rates: that list is rebuilt when the server config is reloaded, so an index could
 * silently come to mean a different rate between the moment the client chose it and the moment the server reads it.
 * A rate that is no longer usable is rejected instead ({@link RejectionReason#RATE_NOT_USABLE}).
 *
 * <p><b>Sequence.</b> See {@link SequenceTracker} for how sequence numbers start, compare and wrap.
 *
 * <p><b>Wire format</b> (in order):
 * <ol>
 *   <li>{@code on}: one byte, 0 or 1; any other value is rejected;</li>
 *   <li>{@code rateQuarters}: VarInt; 1 to {@value Protocol#MAX_RATE_QUARTERS} when {@code on}, exactly 0 when
 *       off;</li>
 *   <li>{@code sequence}: int, four bytes big-endian; any value.</li>
 * </ol>
 *
 * @param on           true to turn the field on (or change its rate), false to turn it off
 * @param rateQuarters the preset's rate in quarter-steps when {@code on}; 0 when off
 * @param sequence     the client's sequence number for this request
 */
public record FieldRequest(boolean on, int rateQuarters, int sequence) {
    public FieldRequest {
        if (on && (rateQuarters < 1 || rateQuarters > Protocol.MAX_RATE_QUARTERS)) {
            throw new IllegalArgumentException("rate in quarters must be 1 to " + Protocol.MAX_RATE_QUARTERS
                    + " for an on request: " + rateQuarters);
        }
        if (!on && rateQuarters != 0) {
            throw new IllegalArgumentException("an off request carries no rate: " + rateQuarters);
        }
    }

    /** A request to turn the field on at {@code rateQuarters}, or to change an active field to that rate. */
    public static FieldRequest on(int rateQuarters, int sequence) {
        return new FieldRequest(true, rateQuarters, sequence);
    }

    /** A request to turn the field off. */
    public static FieldRequest off(int sequence) {
        return new FieldRequest(false, 0, sequence);
    }

    public void write(WireWriter out) {
        Wire.writeBoolean(out, on);
        out.writeVarInt(rateQuarters);
        out.writeInt(sequence);
    }

    /** Reads and validates a request. @throws WireException if it is malformed or out of bounds */
    public static FieldRequest read(WireReader in) {
        boolean on = Wire.readBoolean(in, "field request state");
        int rate = on
                ? Wire.readVarInt(in, 1, Protocol.MAX_RATE_QUARTERS, "field request rate")
                : Wire.readVarInt(in, 0, 0, "field request rate (off)");
        int sequence = in.readInt();
        return Wire.build("field request", () -> new FieldRequest(on, rate, sequence));
    }
}
