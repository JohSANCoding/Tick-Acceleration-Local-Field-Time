package localtime.net;

/**
 * The reading side of a payload buffer, reduced to what LocalTime's messages use, so that their encoding and
 * validation are pure code testable on a plain JVM. In the game it is backed by a {@code FriendlyByteBuf}
 * ({@link ByteBufWire}); the encodings are vanilla's (VarInt, VarLong, big-endian int and long, VarInt-length-prefixed
 * UTF-8).
 *
 * <p>An implementation throws a {@link RuntimeException} when the buffer ends early or a VarInt is malformed.
 */
public interface WireReader {
    /** Reads one byte as 0 to 255. */
    int readUnsignedByte();

    int readVarInt();

    long readVarLong();

    /** Reads four bytes, big-endian. */
    int readInt();

    /** Reads eight bytes, big-endian. */
    long readLong();

    /** Reads a VarInt-length-prefixed UTF-8 string of at most {@code maxLength} characters. */
    String readUtf(int maxLength);

    /** Bytes left to read. */
    int remaining();
}
