package localfieldtime.net;

import net.minecraft.network.FriendlyByteBuf;

/** {@link WireReader} and {@link WireWriter} over a {@link FriendlyByteBuf}, using vanilla's encodings. */
final class ByteBufWire implements WireReader, WireWriter {
    private final FriendlyByteBuf buf;

    ByteBufWire(FriendlyByteBuf buf) {
        this.buf = buf;
    }

    @Override
    public int readUnsignedByte() {
        return buf.readUnsignedByte();
    }

    @Override
    public int readVarInt() {
        return buf.readVarInt();
    }

    @Override
    public long readVarLong() {
        return buf.readVarLong();
    }

    @Override
    public int readInt() {
        return buf.readInt();
    }

    @Override
    public long readLong() {
        return buf.readLong();
    }

    @Override
    public String readUtf(int maxLength) {
        return buf.readUtf(maxLength);
    }

    @Override
    public int remaining() {
        return buf.readableBytes();
    }

    @Override
    public void writeByte(int value) {
        buf.writeByte(value);
    }

    @Override
    public void writeVarInt(int value) {
        buf.writeVarInt(value);
    }

    @Override
    public void writeVarLong(long value) {
        buf.writeVarLong(value);
    }

    @Override
    public void writeInt(int value) {
        buf.writeInt(value);
    }

    @Override
    public void writeLong(long value) {
        buf.writeLong(value);
    }

    @Override
    public void writeUtf(String value) {
        buf.writeUtf(value, Protocol.MAX_DIMENSION_ID_LENGTH);
    }
}
