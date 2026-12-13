package localfieldtime.net;

import java.util.UUID;
import java.util.function.Supplier;

/** Strict primitives shared by the message codecs. Pure. */
final class Wire {
    private Wire() {
    }

    static void writeBoolean(WireWriter out, boolean value) {
        out.writeByte(value ? 1 : 0);
    }

    /** Reads a boolean byte; anything but 0 or 1 is rejected (vanilla would read any non-zero byte as true). */
    static boolean readBoolean(WireReader in, String what) {
        int b = in.readUnsignedByte();
        if (b > 1) {
            throw new WireException(what + ": boolean byte must be 0 or 1, got " + b);
        }
        return b == 1;
    }

    /** Writes a UUID as two big-endian longs, most significant first (vanilla's encoding). */
    static void writeUuid(WireWriter out, UUID value) {
        out.writeLong(value.getMostSignificantBits());
        out.writeLong(value.getLeastSignificantBits());
    }

    static UUID readUuid(WireReader in) {
        long most = in.readLong();
        long least = in.readLong();
        return new UUID(most, least);
    }

    /** Reads a VarInt and checks {@code min <= value <= max}. */
    static int readVarInt(WireReader in, int min, int max, String what) {
        int value = in.readVarInt();
        if (value < min || value > max) {
            throw new WireException(what + " out of range [" + min + ", " + max + "]: " + value);
        }
        return value;
    }

    /**
     * Reads a VarInt element count and checks that it is not negative and that {@code count * minBytesEach} bytes
     * can still follow, so that a forged count cannot make the receiver allocate more than the payload's size.
     */
    static int readCount(WireReader in, int minBytesEach, int max, String what) {
        int count = in.readVarInt();
        if (count < 0 || count > max || count > in.remaining() / minBytesEach) {
            throw new WireException(what + ": count " + count + " is negative, above " + max
                    + " or longer than the remaining " + in.remaining() + " bytes allow");
        }
        return count;
    }

    /** Builds a decoded value; the constructor's {@link IllegalArgumentException} becomes a {@link WireException}. */
    static <T> T build(String what, Supplier<T> constructor) {
        try {
            return constructor.get();
        } catch (IllegalArgumentException e) {
            throw new WireException(what + ": " + e.getMessage());
        }
    }
}
