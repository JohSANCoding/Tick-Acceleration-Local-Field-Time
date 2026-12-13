package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FieldRequestTest {
    private static FieldRequest roundTrip(FieldRequest request) {
        ArrayWire wire = new ArrayWire();
        request.write(wire);
        wire.flip();
        FieldRequest read = FieldRequest.read(wire);
        assertEquals(0, wire.remaining(), "every byte consumed");
        return read;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 4, 16, 32, 2048})
    void onRequestsRoundTrip(int rate) {
        for (int seq : new int[] {1, 0, -1, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            FieldRequest r = FieldRequest.on(rate, seq);
            assertEquals(r, roundTrip(r));
        }
    }

    @Test
    void offRequestRoundTrips() {
        FieldRequest r = FieldRequest.off(7);
        assertEquals(new FieldRequest(false, 0, 7), r);
        assertEquals(r, roundTrip(r));
    }

    @Test
    void wireLayoutIsPinned() {
        ArrayWire wire = new ArrayWire();
        FieldRequest.on(16, 0x01020304).write(wire);
        assertArrayEquals(new byte[] {1, 16, 1, 2, 3, 4}, wire.bytes());
        ArrayWire off = new ArrayWire();
        FieldRequest.off(-1).write(off);
        assertArrayEquals(new byte[] {0, 0, -1, -1, -1, -1}, off.bytes());
    }

    @Test
    void constructorRejectsInvalidRequests() {
        assertThrows(IllegalArgumentException.class, () -> FieldRequest.on(0, 1));
        assertThrows(IllegalArgumentException.class, () -> FieldRequest.on(-4, 1));
        assertThrows(IllegalArgumentException.class, () -> FieldRequest.on(2049, 1));
        assertThrows(IllegalArgumentException.class, () -> new FieldRequest(false, 16, 1));
    }

    @Test
    void booleanByteOtherThanZeroOrOneIsRejected() {
        assertThrows(WireException.class, () -> FieldRequest.read(ArrayWire.of((byte) 2, (byte) 16, 0, 0, 0, 1)));
        assertThrows(WireException.class, () -> FieldRequest.read(ArrayWire.of((byte) 0xFF, (byte) 16, 0, 0, 0, 1)));
    }

    @Test
    void outOfRangeRateIsRejected() {
        assertThrows(WireException.class, () -> FieldRequest.read(ArrayWire.of((byte) 1, (byte) 0, 0, 0, 0, 1)));
        ArrayWire big = new ArrayWire();
        big.writeByte(1);
        big.writeVarInt(2049);
        big.writeInt(1);
        assertThrows(WireException.class, () -> FieldRequest.read(big.flip()));
        ArrayWire negative = new ArrayWire();
        negative.writeByte(1);
        negative.writeVarInt(-16);
        negative.writeInt(1);
        assertThrows(WireException.class, () -> FieldRequest.read(negative.flip()));
    }

    @Test
    void offWithARateIsRejected() {
        assertThrows(WireException.class, () -> FieldRequest.read(ArrayWire.of((byte) 0, (byte) 16, 0, 0, 0, 1)));
    }

    @Test
    void truncatedRequestFails() {
        assertThrows(RuntimeException.class, () -> FieldRequest.read(ArrayWire.of((byte) 1, (byte) 16, 0, 0)));
        assertThrows(RuntimeException.class, () -> FieldRequest.read(ArrayWire.of()));
    }
}
