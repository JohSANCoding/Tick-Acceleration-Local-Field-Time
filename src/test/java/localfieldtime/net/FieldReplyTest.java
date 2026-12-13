package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import localfieldtime.field.EffectiveTick;
import org.junit.jupiter.api.Test;

class FieldReplyTest {
    private static FieldReply roundTrip(FieldReply reply) {
        ArrayWire wire = new ArrayWire();
        reply.write(wire);
        wire.flip();
        FieldReply read = FieldReply.read(wire);
        assertEquals(0, wire.remaining(), "every byte consumed");
        return read;
    }

    private static ArrayWire encoded(int sequence, int active, int rate, long tick, int reason) {
        ArrayWire w = new ArrayWire();
        w.writeInt(sequence);
        w.writeByte(active);
        w.writeVarInt(rate);
        w.writeVarLong(tick);
        w.writeVarInt(reason);
        return w.flip();
    }

    @Test
    void everyReasonRoundTrips() {
        for (RejectionReason reason : RejectionReason.values()) {
            FieldReply active = new FieldReply(3, true, 16, 1234L, reason);
            assertEquals(active, roundTrip(active));
            FieldReply inactive = new FieldReply(-3, false, 0, 0L, reason);
            assertEquals(inactive, roundTrip(inactive));
        }
    }

    @Test
    void extremeValuesRoundTrip() {
        FieldReply r = new FieldReply(Integer.MIN_VALUE, true, 2048, EffectiveTick.MAX, RejectionReason.NONE);
        assertEquals(r, roundTrip(r));
        FieldReply slow = new FieldReply(Integer.MAX_VALUE, true, 1, (long) Integer.MAX_VALUE + 1, RejectionReason.STALE);
        assertEquals(slow, roundTrip(slow));
    }

    @Test
    void constructorRejectsInconsistentReplies() {
        assertThrows(IllegalArgumentException.class, () -> new FieldReply(1, true, 0, 1, RejectionReason.NONE));
        assertThrows(IllegalArgumentException.class, () -> new FieldReply(1, true, 4, 1, RejectionReason.NONE));
        assertThrows(IllegalArgumentException.class, () -> new FieldReply(1, false, 16, 1, RejectionReason.NONE));
        assertThrows(IllegalArgumentException.class, () -> new FieldReply(1, true, 16, -1, RejectionReason.NONE));
        assertThrows(IllegalArgumentException.class,
                () -> new FieldReply(1, true, 16, EffectiveTick.MAX + 1, RejectionReason.NONE), "above 2^32 - 1");
        assertThrows(IllegalArgumentException.class,
                () -> new FieldReply(1, true, 16, Long.MAX_VALUE, RejectionReason.NONE));
        assertThrows(NullPointerException.class, () -> new FieldReply(1, true, 16, 1, null));
    }

    @Test
    void decodeAcceptsAValidEncoding() {
        assertEquals(new FieldReply(9, true, 32, 77, RejectionReason.DIMENSION_FULL),
                FieldReply.read(encoded(9, 1, 32, 77, 3)));
        assertEquals(new FieldReply(9, false, 0, EffectiveTick.MAX, RejectionReason.NOT_ALIVE),
                FieldReply.read(encoded(9, 0, 0, EffectiveTick.MAX, 5)));
    }

    /** Server tick counter around its signed wrap: every effective tick it yields makes a valid reply. */
    @Test
    void effectiveTicksAcrossTheCounterWrapMakeValidReplies() {
        for (int counter : new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE, -1, 0}) {
            for (boolean next : new boolean[] {false, true}) {
                long tick = EffectiveTick.of(counter, next);
                FieldReply r = new FieldReply(1, true, 16, tick, RejectionReason.NONE);
                assertEquals(r, roundTrip(r), "counter " + counter + ", next " + next);
            }
        }
    }

    @Test
    void decodeRejectsMalformedValues() {
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 2, 16, 1, 0)), "boolean byte 2");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 0, 1, 0)), "active with rate 0");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 4, 1, 0)), "active at normal speed");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 4096, 1, 0)), "rate above 512x");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 0, 16, 1, 0)), "inactive with a rate");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 16, -5, 0)), "negative tick");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 16, 1L << 32, 0)), "tick above 2^32 - 1");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 16, 1, 6)), "unknown reason");
        assertThrows(WireException.class, () -> FieldReply.read(encoded(1, 1, 16, 1, -1)), "negative reason");
    }

    @Test
    void truncatedReplyFails() {
        assertThrows(RuntimeException.class, () -> FieldReply.read(ArrayWire.of(0, 0, 0, 1, 1)));
    }
}
