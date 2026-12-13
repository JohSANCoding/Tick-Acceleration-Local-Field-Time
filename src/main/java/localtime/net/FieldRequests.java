package localtime.net;

import java.util.OptionalInt;
import java.util.UUID;
import localtime.LocalTime;
import localtime.field.FieldManager;
import localtime.field.FieldRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server side of {@link FieldRequest} (Local-Time.md, page 5: "Server derives sender, center and radius, rejects stale
 * or unauthorized requests, and returns the applied rate, effective tick and rejection reason").
 *
 * <p>The decision is {@link #handle}, which returns the reply as a value; {@link #onPayload} only adds the sender
 * lookup and the send, so tests can check the decision with mock players, which have no real connection.
 *
 * <p>Rules, in order:
 * <ol>
 *   <li>The sender is the connection's player. Centre and radius are never taken from the client; the request holds
 *       neither.</li>
 *   <li>A request that runs after its session has ended (the arrival connection is no longer the player's live one,
 *       or the player is no longer the live player of its UUID, see {@link #isLiveSession}) is dropped: no reply, no
 *       sequence recorded, no field change.</li>
 *   <li>A request whose sequence is not newer than the last one accepted from that player is rejected as
 *       {@link RejectionReason#STALE} and changes nothing ({@link SequenceTracker} defines start and wrap-around).
 *       Sequence state is forgotten when the player logs out and when it logs in, and when the server starts or
 *       stops.</li>
 *   <li>"On" goes through {@link FieldManager#activate}, which checks authority, that the player is alive, rate and
 *       the per-dimension limit in that order. A rejected request still consumes its sequence. For a field already active in the player's dimension at another rate it changes the rate, which
 *       takes effect at the next level tick (page 2: "While active, change speed at the next server boundary").</li>
 *   <li>"Off" goes through {@link FieldManager#deactivate(ServerPlayer)} and always succeeds, whatever the player's
 *       authority and the server's settings (DECISIONS.md, D11).</li>
 * </ol>
 *
 * <p>Server thread only.
 */
public final class FieldRequests {
    private static final SequenceTracker<UUID> SEQUENCES = new SequenceTracker<>();

    private FieldRequests() {
    }

    /**
     * Payload handler; NeoForge queues it to the server thread, so it may run after the sender's session has ended.
     * Replies to the sender only.
     *
     * <p>Network boundary: the payload is dropped unless the listener it arrived on is still the player's current game
     * listener ({@code context.listener() == player.connection}) and its connection is still open
     * ({@code context.connection().isConnected()}). {@link #handle} then also requires the player to be the live
     * player of its UUID.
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
     * Applies {@code request} from {@code player} and returns the reply to send to that player, or {@code null} for
     * no reply: if no server is running (no {@link FieldManager}), or if {@code player} is no longer a live session
     * ({@link #isLiveSession}). A request dropped for either reason changes nothing and records no sequence. See the
     * class comment for the rules and {@link FieldReply} for the meaning of each reply field.
     */
    public static FieldReply handle(ServerPlayer player, FieldRequest request) {
        if (!isLiveSession(player)) {
            // Queued work that outlived its session (logout, or a newer login with the same UUID): drop it silently.
            return null;
        }
        FieldManager manager = FieldManager.get(player.server);
        if (manager == null) {
            LocalTime.LOGGER.warn("Field request from {} with no running field manager", player.getGameProfile().getName());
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
                manager.effectiveTick(player.serverLevel()), reason);
    }

    /**
     * Whether {@code player} is still the live session of its UUID: the player list's current instance for that UUID
     * is this same object, and the player has not disconnected. Vanilla marks a player disconnected
     * ({@code ServerPlayer.disconnect()}) and then removes it from the player list ({@code PlayerList.remove}, which
     * fires the logout event first) in one step on the server thread, and a later login or respawn for the same UUID
     * puts a new object in the list, so a request still holding the old object is refused after any of these.
     * ({@link #onPayload} asks the context for the player when the queued handler runs, so after a respawn it gets
     * the new object, which is live.)
     */
    public static boolean isLiveSession(ServerPlayer player) {
        return !player.hasDisconnected() && player.server.getPlayerList().getPlayer(player.getUUID()) == player;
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
