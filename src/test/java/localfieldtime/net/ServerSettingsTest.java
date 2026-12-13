package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ServerSettingsTest {
    private static ServerSettings roundTrip(ServerSettings settings) {
        ArrayWire wire = new ArrayWire();
        settings.write(wire);
        wire.flip();
        ServerSettings read = ServerSettings.read(wire);
        assertEquals(0, wire.remaining(), "every byte consumed");
        return read;
    }

    @Test
    void defaultSettingsRoundTrip() {
        ServerSettings s = new ServerSettings(8, List.of(1, 2, 8, 16, 32));
        assertEquals(s, roundTrip(s));
    }

    @Test
    void emptyUsableListIsLegalAndRoundTrips() {
        ServerSettings s = new ServerSettings(1, List.of());
        assertEquals(s, roundTrip(s));
        assertEquals(List.of(), roundTrip(s).usableRates());
    }

    @Test
    void orderIsKept() {
        ServerSettings s = new ServerSettings(32, List.of(2048, 1, 32, 3));
        assertEquals(List.of(2048, 1, 32, 3), roundTrip(s).usableRates());
    }

    @Test
    void everyFieldRateRoundTrips() {
        List<Integer> all = new ArrayList<>();
        for (int q = 1; q <= 2048; q++) {
            if (q != 4) {
                all.add(q);
            }
        }
        ServerSettings s = new ServerSettings(32, all);
        assertEquals(s, roundTrip(s));
    }

    @Test
    void constructorRejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> new ServerSettings(0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ServerSettings(33, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ServerSettings(8, List.of(4)));
        assertThrows(IllegalArgumentException.class, () -> new ServerSettings(8, List.of(0)));
        assertThrows(IllegalArgumentException.class, () -> new ServerSettings(8, List.of(2049)));
        assertThrows(IllegalArgumentException.class, () -> new ServerSettings(8, List.of(16, 16)));
    }

    private static ArrayWire encoded(int radius, int count, int... rates) {
        ArrayWire w = new ArrayWire();
        w.writeVarInt(radius);
        w.writeVarInt(count);
        for (int q : rates) {
            w.writeVarInt(q);
        }
        return w.flip();
    }

    @Test
    void decodeAcceptsRadius32AndRejects33() {
        assertEquals(32, ServerSettings.read(encoded(32, 0)).radius());
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(33, 0)), "radius 33");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(1024, 0)), "radius 1024");
    }

    @Test
    void decodeRejectsMalformedSettings() {
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(0, 0)), "radius 0");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(-8, 0)), "negative radius");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(8, 3, 1, 2)), "count above bytes");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(8, -1)), "negative count");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(8, 2, 16, 16)), "duplicate");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(8, 1, 4)), "normal speed");
        assertThrows(WireException.class, () -> ServerSettings.read(encoded(8, 1, -16)), "negative rate");
    }
}
