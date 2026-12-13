package localtime.net;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Server to client: what the client needs of the server config to cycle presets and label the HUD. Pure value with
 * its wire encoding.
 *
 * <p>{@code usableRates} is the server's list of usable preset rates (DECISIONS.md, D10), in order. It may be empty
 * (D11): then no field can be activated, but turning a field off still works.
 *
 * <p><b>Wire format</b> (in order):
 * <ol>
 *   <li>{@code radius}: VarInt, 1 to {@value Protocol#MAX_RADIUS};</li>
 *   <li>count: VarInt, 0 to {@value Protocol#MAX_RATE_QUARTERS} and at most the remaining bytes;</li>
 *   <li>per rate: VarInt, {@link Protocol#isFieldRate}; rates must be distinct.</li>
 * </ol>
 *
 * @param radius      the field radius in blocks
 * @param usableRates the usable preset rates in quarter-steps, in the server's order; immutable, possibly empty
 */
public record ServerSettings(int radius, List<Integer> usableRates) {
    public ServerSettings {
        if (!Protocol.isRadius(radius)) {
            throw new IllegalArgumentException("radius out of range: " + radius);
        }
        usableRates = List.copyOf(usableRates);
        Set<Integer> seen = new HashSet<>();
        for (int q : usableRates) {
            if (!Protocol.isFieldRate(q)) {
                throw new IllegalArgumentException("not a field rate: " + q);
            }
            if (!seen.add(q)) {
                throw new IllegalArgumentException("duplicate rate: " + q);
            }
        }
    }

    public void write(WireWriter out) {
        out.writeVarInt(radius);
        out.writeVarInt(usableRates.size());
        for (int q : usableRates) {
            out.writeVarInt(q);
        }
    }

    /** Reads and validates settings. @throws WireException if they are malformed or out of bounds */
    public static ServerSettings read(WireReader in) {
        int radius = in.readVarInt();
        int count = Wire.readCount(in, 1, Protocol.MAX_RATE_QUARTERS, "usable rates");
        List<Integer> rates = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            rates.add(in.readVarInt());
        }
        return Wire.build("server settings", () -> new ServerSettings(radius, rates));
    }
}
