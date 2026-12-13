package localfieldtime.net;

/**
 * The reading side of a payload buffer, reduced to what the mod's messages use, so their encoding and validation are
 * unit-tested. In the game it is a {@code FriendlyByteBuf} ({@link ByteBufWire}) with vanilla's encodings. An
 * implementation throws a {@link RuntimeException} when the buffer ends early or a VarInt is malformed.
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
