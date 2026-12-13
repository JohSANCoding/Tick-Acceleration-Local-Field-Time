package localfieldtime.net;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Server to client: what the client needs of the server config to cycle presets and label the HUD, as a value with
 * its wire encoding. The usable rates may be empty: then no field can be activated, but "off" still works. Wire:
 * VarInt radius, VarInt count (bounded by the remaining bytes), then one VarInt per distinct rate.
 *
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
