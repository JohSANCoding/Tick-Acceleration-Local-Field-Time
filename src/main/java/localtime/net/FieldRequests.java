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
 *   <li>A request whose sequence is not newer than the last one accepted from that player is rejected as
 *       {@link RejectionReason#STALE} and changes nothing ({@link SequenceTracker} defines start and wrap-around).
 *       Sequence state is forgotten when the player disconnects and when the server starts or stops.</li>
 *   <li>"On" goes through {@link FieldManager#activate}, which checks authority, rate and the per-dimension limit in
 *       that order. For a field already active in the player's dimension at another rate it changes the rate, which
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

    /** Payload handler; NeoForge runs it on the server thread. Replies to the sender only. */
    static void onPayload(Payloads.Request payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        FieldReply reply = handle(player, payload.message());
        if (reply != null) {
            FieldSync.send(player, new Payloads.Reply(reply));
        }
    }

    /**
     * Applies {@code request} from {@code player} and returns the reply to send to that player, or {@code null} if no
     * server is running (no {@link FieldManager}). See the class comment for the rules and {@link FieldReply} for the
     * meaning of each reply field.
     */
    public static FieldReply handle(ServerPlayer player, FieldRequest request) {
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

    /** The last sequence accepted from {@code player}, or empty. For tests and diagnostics. */
    public static OptionalInt lastAcceptedSequence(UUID player) {
        return SEQUENCES.lastAccepted(player);
    }

    /** Registers the game-bus listeners. Called once from {@link Network#register}. */
    static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class,
                event -> SEQUENCES.forget(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener(ServerAboutToStartEvent.class, event -> SEQUENCES.clear());
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> SEQUENCES.clear());
    }
}
