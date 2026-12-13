package localtime.net;

import localtime.LocalTime;
import localtime.config.ServerConfig;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Registers LocalTime's payloads (Local-Time.md, page 5) and forwards server config changes to {@link FieldSync}.
 * Loaded on both sides; it refers to no client class.
 *
 * <p>All payloads use protocol version {@value Protocol#VERSION} and are required: the mod is needed on both sides,
 * and NeoForge refuses a connection that lacks them or has another version. Handlers run on the receiving side's main
 * thread (NeoForge's default, {@code HandlerThread.MAIN}).
 *
 * <p>Server-to-client payloads are passed to the {@link ClientboundHandler} that client-only code installs with
 * {@link #setClientHandler}, together with the connection they arrived on ({@code IPayloadContext.connection()}), so
 * that the client side can drop a message queued before its session ended. On a dedicated server none is installed,
 * and none is needed: a server never receives client-bound payloads.
 */
public final class Network {
    private static volatile ClientboundHandler clientHandler;

    private Network() {
    }

    /**
     * Registers the payloads and the config listeners on the mod bus, and {@link FieldSync}'s and
     * {@link FieldRequests}' listeners on the game bus. Called once from the mod constructor.
     */
    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, Network::onRegisterPayloads);
        // Lowest priority: ServerConfig's own listener (normal priority) has rebuilt the usable rates by then.
        modBus.addListener(EventPriority.LOWEST, ModConfigEvent.Loading.class, Network::onServerConfigChanged);
        modBus.addListener(EventPriority.LOWEST, ModConfigEvent.Reloading.class, Network::onServerConfigChanged);
        FieldSync.registerEvents();
        FieldRequests.registerEvents();
    }

    /** Installs the client's receiver of server-to-client messages. Called once from client-only setup. */
    public static void setClientHandler(ClientboundHandler handler) {
        clientHandler = handler;
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(Protocol.VERSION);
        registrar.playToServer(Payloads.Request.TYPE, Payloads.Request.CODEC, FieldRequests::onPayload);
        registrar.playToClient(Payloads.Reply.TYPE, Payloads.Reply.CODEC, (payload, context) -> {
            ClientboundHandler h = clientHandler;
            if (h != null) {
                h.onReply(payload.message(), context.connection());
            }
        });
        registrar.playToClient(Payloads.Fields.TYPE, Payloads.Fields.CODEC, (payload, context) -> {
            ClientboundHandler h = clientHandler;
            if (h != null) {
                h.onFieldStates(payload.message(), context.connection());
            }
        });
        registrar.playToClient(Payloads.Settings.TYPE, Payloads.Settings.CODEC, (payload, context) -> {
            ClientboundHandler h = clientHandler;
            if (h != null) {
                h.onSettings(payload.message(), context.connection());
            }
        });
    }

    private static void onServerConfigChanged(ModConfigEvent event) {
        if (event.getConfig().getSpec() != ServerConfig.SPEC) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            // Reloads arrive on the config watcher thread; the broadcast must run on the server thread.
            server.execute(() -> FieldSync.onServerConfigChanged(server));
        }
    }
}
