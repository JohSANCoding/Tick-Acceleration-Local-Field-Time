package localfieldtime.net;

import java.util.OptionalInt;
import java.util.UUID;
import localfieldtime.LocalFieldTime;
import localfieldtime.field.FieldManager;
import localfieldtime.field.FieldRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server side of {@link FieldRequest}: drops requests that outlived their session, rejects stale sequences (which still
 * change nothing), then applies "on" through {@link FieldManager#activate} and "off", which always succeeds. The
 * decision is {@link #handle}, separate from {@link #onPayload}'s lookup and send so tests can use mock players.
 * Sequence state is forgotten at login, logout, server start and stop. Server thread only.
 */
public final class FieldRequests {
    private static final SequenceTracker<UUID> SEQUENCES = new SequenceTracker<>();

    private FieldRequests() {
    }

    /**
     * Payload handler, queued to the server thread by NeoForge and so possibly run after the session ended: dropped
     * unless it arrived on the player's current, still open connection. Replies to the sender only.
     */
    static void onPayload(Payloads.Request payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (context.listener() != player.connection || !context.connection().isConnected()) {
            return;
        }
        FieldReply reply = handle(player, payload.message());
        if (reply != null) {
            FieldSync.send(player, new Payloads.Reply(reply));
        }
    }

    /**
     * Applies {@code request} and returns the reply for {@code player}, or {@code null} (nothing changed, no sequence
     * recorded) when no server is running or the player is no longer a live session.
     */
    public static FieldReply handle(ServerPlayer player, FieldRequest request) {
        if (!isLiveSession(player)) {
            // Queued work that outlived its session (logout, or a newer login with the same UUID): drop it silently.
            return null;
        }
        FieldManager manager = FieldManager.get(player.level().getServer());
        if (manager == null) {
            LocalFieldTime.LOGGER.warn("Field request from {} with no running field manager",
                    player.getGameProfile().name());
            return null;
        }
        UUID id = player.getUUID();
        RejectionReason reason;
        if (!SEQUENCES.tryAccept(id, request.sequence())) {
            reason = RejectionReason.STALE;
        } else if (request.on()) {
            reason = RejectionReason.of(manager.activate(player, request.rateQuarters()));
        } else {
            manager.deactivate(player);
            reason = RejectionReason.NONE;
        }
        FieldRegistry.ActiveField<ResourceKey<Level>> field = manager.activeField(id);
        boolean active = field != null;
        return new FieldReply(request.sequence(), active, active ? field.rateQuarters() : 0,
                manager.effectiveTick(player.level()), reason);
    }

    /**
     * Whether {@code player} has not disconnected and is still the player list's object for its UUID. A logout,
     * relogin or respawn replaces that object, so a request holding the old one is refused.
     */
    public static boolean isLiveSession(ServerPlayer player) {
        return !player.hasDisconnected()
                && player.level().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    /** The last sequence accepted from {@code player}, or empty. For tests and diagnostics. */
    public static OptionalInt lastAcceptedSequence(UUID player) {
        return SEQUENCES.lastAccepted(player);
    }

    /** Registers the game-bus listeners. Called once from {@link Network#register}. */
    static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class,
                event -> SEQUENCES.forget(event.getEntity().getUUID()));
        // Also on login: whatever happened before, a new session starts with no sequence (it then accepts 1).
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class,
                event -> SEQUENCES.forget(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener(ServerAboutToStartEvent.class, event -> SEQUENCES.clear());
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> SEQUENCES.clear());
    }
}
