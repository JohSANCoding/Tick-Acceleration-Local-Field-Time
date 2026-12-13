package localtime.net;

import io.netty.handler.codec.DecoderException;
import java.util.function.Function;
import localtime.LocalTime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * LocalTime's {@link CustomPacketPayload}s. Each wraps one pure message whose class documents its wire format; the
 * codecs here only adapt {@link FriendlyByteBuf} to that message's {@code write} and {@code read}. A malformed
 * payload fails decoding with a {@link DecoderException}, which closes the connection that sent it.
 *
 * <p>Registered by {@link Network} with protocol version {@value Protocol#VERSION}.
 */
public final class Payloads {
    private Payloads() {
    }

    /** Client to server: {@link FieldRequest}. */
    public record Request(FieldRequest message) implements CustomPacketPayload {
        public static final Type<Request> TYPE = typeOf("field_request");
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC =
                codec((m, w) -> m.message().write(w), r -> new Request(FieldRequest.read(r)));

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    /** Server to client: {@link FieldReply}, to the requester only. */
    public record Reply(FieldReply message) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = typeOf("field_reply");
        public static final StreamCodec<FriendlyByteBuf, Reply> CODEC =
                codec((m, w) -> m.message().write(w), r -> new Reply(FieldReply.read(r)));

        @Override
        public Type<Reply> type() {
            return TYPE;
        }
    }

    /** Server to client: {@link FieldStates} of the receiver's dimension. */
    public record Fields(FieldStates message) implements CustomPacketPayload {
        public static final Type<Fields> TYPE = typeOf("field_states");
        public static final StreamCodec<FriendlyByteBuf, Fields> CODEC =
                codec((m, w) -> m.message().write(w), r -> new Fields(FieldStates.read(r)));

        @Override
        public Type<Fields> type() {
            return TYPE;
        }
    }

    /** Server to client: {@link ServerSettings}. */
    public record Settings(ServerSettings message) implements CustomPacketPayload {
        public static final Type<Settings> TYPE = typeOf("server_settings");
        public static final StreamCodec<FriendlyByteBuf, Settings> CODEC =
                codec((m, w) -> m.message().write(w), r -> new Settings(ServerSettings.read(r)));

        @Override
        public Type<Settings> type() {
            return TYPE;
        }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> typeOf(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(LocalTime.MODID, path));
    }

    private interface Encoder<T> {
        void encode(T value, WireWriter out);
    }

    private static <T> StreamCodec<FriendlyByteBuf, T> codec(Encoder<T> encoder, Function<WireReader, T> decoder) {
        return StreamCodec.of(
                (buf, value) -> encoder.encode(value, new ByteBufWire(buf)),
                buf -> {
                    try {
                        return decoder.apply(new ByteBufWire(buf));
                    } catch (WireException e) {
                        throw new DecoderException("LocalTime payload rejected: " + e.getMessage(), e);
                    }
                });
    }
}
