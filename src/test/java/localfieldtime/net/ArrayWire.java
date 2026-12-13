package localfieldtime.net;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Test helper: a {@link WireWriter} and {@link WireReader} over a byte array with vanilla's encodings (VarInt and
 * VarLong as little-endian base-128 groups, big-endian int and long, VarInt-byte-length-prefixed UTF-8). The game uses
 * {@code FriendlyByteBuf} instead; a GameTest checks the same round trips through it.
 */
final class ArrayWire implements WireWriter, WireReader {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private byte[] in;
    private int position;

    /** A writer; call {@link #flip()} to read back what was written. */
    ArrayWire() {
    }

    /** A reader of {@code bytes}, each given as an int and truncated to its low eight bits. */
    static ArrayWire of(int... bytes) {
        ArrayWire w = new ArrayWire();
        w.in = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            w.in[i] = (byte) bytes[i];
        }
        return w;
    }

    /** Switches from writing to reading the bytes written so far. */
    ArrayWire flip() {
        in = out.toByteArray();
        position = 0;
        return this;
    }

    byte[] bytes() {
        return in != null ? Arrays.copyOf(in, in.length) : out.toByteArray();
    }

    @Override
    public void writeByte(int value) {
        out.write(value & 0xFF);
    }

    @Override
    public void writeVarInt(int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    @Override
    public void writeVarLong(long value) {
        while ((value & ~0x7FL) != 0) {
            out.write((int) (value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write((int) value);
    }

    @Override
    public void writeInt(int value) {
        for (int shift = 24; shift >= 0; shift -= 8) {
            out.write((value >>> shift) & 0xFF);
        }
    }

    @Override
    public void writeLong(long value) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            out.write((int) (value >>> shift) & 0xFF);
        }
    }

    @Override
    public void writeUtf(String value) {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(utf8.length);
        out.write(utf8, 0, utf8.length);
    }

    @Override
    public int readUnsignedByte() {
        if (position >= in.length) {
            throw new IndexOutOfBoundsException("end of buffer");
        }
        return in[position++] & 0xFF;
    }

    @Override
    public int readVarInt() {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int b = readUnsignedByte();
            value |= (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new IllegalStateException("VarInt too big");
    }

    @Override
    public long readVarLong() {
        long value = 0;
        for (int i = 0; i < 10; i++) {
            int b = readUnsignedByte();
            value |= (long) (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new IllegalStateException("VarLong too big");
    }

    @Override
    public int readInt() {
        int value = 0;
        for (int i = 0; i < 4; i++) {
            value = (value << 8) | readUnsignedByte();
        }
        return value;
    }

    @Override
    public long readLong() {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | readUnsignedByte();
        }
        return value;
    }

    @Override
    public String readUtf(int maxLength) {
        int length = readVarInt();
        if (length < 0 || length > maxLength * 3 || length > remaining()) {
            throw new IllegalStateException("bad string length " + length);
        }
        String s = new String(in, position, length, StandardCharsets.UTF_8);
        position += length;
        if (s.length() > maxLength) {
            throw new IllegalStateException("string longer than " + maxLength);
        }
        return s;
    }

    @Override
    public int remaining() {
        return in.length - position;
    }
}
