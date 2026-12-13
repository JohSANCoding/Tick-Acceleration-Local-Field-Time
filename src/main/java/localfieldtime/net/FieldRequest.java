package localfieldtime.net;

/**
 * Client to server: "turn my field on at this preset" or "off", as a value with its wire encoding. Sender, centre and
 * radius are the server's, never read from a request. The preset is named by its rate, not its list position, since
 * a config reload can reorder the list. Sequence numbers: {@link SequenceTracker}. Wire: byte on (0 or 1), VarInt
 * rate (1 to {@value Protocol#MAX_RATE_QUARTERS} when on, 0 when off), int sequence.
 *
 * @param on true to turn the field on (or change its rate), false to turn it off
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
