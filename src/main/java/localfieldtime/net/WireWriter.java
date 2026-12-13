package localfieldtime.net;

/** The writing side of a payload buffer; see {@link WireReader} for the encodings. */
public interface WireWriter {
    /** Writes the low eight bits of {@code value}. */
    void writeByte(int value);

    void writeVarInt(int value);

    void writeVarLong(long value);

    void writeInt(int value);

    void writeLong(long value);

    void writeUtf(String value);
}
