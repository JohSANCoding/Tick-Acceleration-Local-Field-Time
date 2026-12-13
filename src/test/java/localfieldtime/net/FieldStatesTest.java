package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FieldStatesTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(-1, -2);

    private static FieldStates roundTrip(FieldStates states) {
        ArrayWire wire = new ArrayWire();
        states.write(wire);
        wire.flip();
        FieldStates read = FieldStates.read(wire);
        assertEquals(0, wire.remaining(), "every byte consumed");
        return read;
    }

    @Test
    void emptySetRoundTrips() {
        FieldStates s = new FieldStates(OVERWORLD, List.of());
        assertEquals(s, roundTrip(s));
    }

    @Test
    void entriesRoundTripInOrder() {
        FieldStates s = new FieldStates("localfieldtime:some/dim-1_x.y", List.of(
                new FieldStates.Entry(B, -7, 2048, 32),
                new FieldStates.Entry(A, Integer.MAX_VALUE, 1, 1)));
        assertEquals(s, roundTrip(s));
    }

    @Test
    void manyEntriesRoundTrip() {
        List<FieldStates.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            entries.add(new FieldStates.Entry(new UUID(i, i * 31L), i, 16, 8));
        }
        FieldStates s = new FieldStates(OVERWORLD, entries);
        assertEquals(s, roundTrip(s));
    }

    @Test
    void fieldOfFindsTheOwnersEntry() {
        FieldStates s = new FieldStates(OVERWORLD, List.of(new FieldStates.Entry(A, 5, 16, 8)));
        assertEquals(5, s.fieldOf(A).entityId());
        assertNull(s.fieldOf(B));
    }

    @Test
    void listIsCopiedAndImmutable() {
        List<FieldStates.Entry> source = new ArrayList<>(List.of(new FieldStates.Entry(A, 5, 16, 8)));
        FieldStates s = new FieldStates(OVERWORLD, source);
        source.clear();
        assertEquals(1, s.fields().size());
        assertThrows(UnsupportedOperationException.class, () -> s.fields().clear());
    }

    @Test
    void constructorRejectsInvalidSets() {
        FieldStates.Entry a = new FieldStates.Entry(A, 5, 16, 8);
        assertThrows(IllegalArgumentException.class, () -> new FieldStates("overworld", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new FieldStates("Minecraft:Overworld", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new FieldStates(OVERWORLD, List.of(a, new FieldStates.Entry(A, 6, 16, 8))), "same owner");
        assertThrows(IllegalArgumentException.class,
                () -> new FieldStates(OVERWORLD, List.of(a, new FieldStates.Entry(B, 5, 16, 8))), "same entity id");
        assertThrows(IllegalArgumentException.class, () -> new FieldStates.Entry(A, 1, 4, 8), "normal speed");
        assertThrows(IllegalArgumentException.class, () -> new FieldStates.Entry(A, 1, 0, 8), "rate 0");
        assertThrows(IllegalArgumentException.class, () -> new FieldStates.Entry(A, 1, 2049, 8), "rate above 512x");
        assertThrows(IllegalArgumentException.class, () -> new FieldStates.Entry(A, 1, 16, 0), "radius 0");
        assertThrows(IllegalArgumentException.class, () -> new FieldStates.Entry(A, 1, 16, 33), "radius too big");
        assertThrows(NullPointerException.class, () -> new FieldStates.Entry(null, 1, 16, 8));
    }

    private static ArrayWire header(String dimension, int count) {
        ArrayWire w = new ArrayWire();
        w.writeUtf(dimension);
        w.writeVarInt(count);
        return w;
    }

    private static void entry(ArrayWire w, UUID owner, int entityId, int rate, int radius) {
        w.writeLong(owner.getMostSignificantBits());
        w.writeLong(owner.getLeastSignificantBits());
        w.writeVarInt(entityId);
        w.writeVarInt(rate);
        w.writeVarInt(radius);
    }

    @Test
    void decodeRejectsACountLargerThanTheBytesAllow() {
        ArrayWire w = header(OVERWORLD, 2);
        entry(w, A, 1, 16, 8);
        assertThrows(WireException.class, () -> FieldStates.read(w.flip()));
        assertThrows(WireException.class, () -> FieldStates.read(header(OVERWORLD, Integer.MAX_VALUE).flip()));
        assertThrows(WireException.class, () -> FieldStates.read(header(OVERWORLD, -1).flip()));
    }

    @Test
    void decodeRejectsInvalidEntries() {
        ArrayWire rate = header(OVERWORLD, 1);
        entry(rate, A, 1, 4, 8);
        assertThrows(WireException.class, () -> FieldStates.read(rate.flip()));
        ArrayWire radius = header(OVERWORLD, 1);
        entry(radius, A, 1, 16, 5000);
        assertThrows(WireException.class, () -> FieldStates.read(radius.flip()));
        ArrayWire duplicate = header(OVERWORLD, 2);
        entry(duplicate, A, 1, 16, 8);
        entry(duplicate, A, 2, 16, 8);
        assertThrows(WireException.class, () -> FieldStates.read(duplicate.flip()));
    }

    @Test
    void decodeAcceptsRadius32AndRejects33() {
        ArrayWire ok = header(OVERWORLD, 1);
        entry(ok, A, 1, 16, 32);
        assertEquals(32, FieldStates.read(ok.flip()).fields().get(0).radius());
        ArrayWire tooBig = header(OVERWORLD, 1);
        entry(tooBig, A, 1, 16, 33);
        assertThrows(WireException.class, () -> FieldStates.read(tooBig.flip()));
    }

    @Test
    void decodeRejectsAnInvalidDimension() {
        assertThrows(WireException.class, () -> FieldStates.read(header("no colon", 0).flip()));
        assertThrows(WireException.class, () -> FieldStates.read(header(":path", 0).flip()));
    }
}
