package localfieldtime.client;

import java.util.List;
import java.util.OptionalInt;
import localfieldtime.field.Field;
import localfieldtime.net.ClientboundHandler;
import localfieldtime.net.FieldReply;
import localfieldtime.net.FieldRequest;
import localfieldtime.net.FieldStates;
import localfieldtime.net.Payloads;
import localfieldtime.net.ServerSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * The game's {@link ClientFieldState}, kept up to date from the server's messages and connection events, with the
 * queries and request sending the controls and HUD use. Client main thread only.
 */
public final class ClientFields {
    private static final ClientFieldState STATE = new ClientFieldState();

    /**
     * Applies the server's messages. A message from another connection than the current one (queued before a logout
     * and run after it) is dropped, so it cannot write into another session's state.
     */
    static final ClientboundHandler HANDLER = new ClientboundHandler() {
        @Override
        public void onSettings(ServerSettings settings, Connection connection) {
            if (isCurrent(connection)) {
                STATE.onSettings(settings);
            }
        }

        @Override
        public void onFieldStates(FieldStates states, Connection connection) {
            if (isCurrent(connection)) {
                syncWithGame();
                STATE.onFieldStates(states);
            }
        }

        @Override
        public void onReply(FieldReply reply, Connection connection) {
            if (isCurrent(connection)) {
                STATE.onReply(reply);
            }
        }
    };

    private ClientFields() {
    }

    public static ClientFieldState state() {
        return STATE;
    }

    public static boolean isOwnFieldActive() {
        return STATE.isOwnFieldActive();
    }

    /** The local player's own field's rate in quarter-steps, or 0 when it is off. */
    public static int ownRateQuarters() {
        return STATE.ownRateQuarters();
    }

    /** The server's usable preset rates in quarter-steps, in order; may be empty. */
    public static List<Integer> usableRates() {
        return STATE.usableRates();
    }

    /** The server's field radius in blocks, or 0 before the settings have arrived. */
    public static int radius() {
        return STATE.radius();
    }

    /** The current dimension's fields centred at their owners' root vehicles, where the client tracks them. */
    public static List<Field> locatedFields() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return List.of();
        }
        return STATE.located(entry -> centreOf(level, entry));
    }

    /**
     * Sends a request to turn the field on at {@code rateQuarters} (or change its rate), or off. Returns the sequence
     * sent, or empty if no connection can carry it.
     */
    public static OptionalInt sendRequest(boolean on, int rateQuarters) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null || !connection.hasChannel(Payloads.Request.TYPE)) {
            return OptionalInt.empty();
        }
        int sequence = STATE.nextSequence();
        FieldRequest request = on ? FieldRequest.on(rateQuarters, sequence) : FieldRequest.off(sequence);
        connection.send(new Payloads.Request(request));
        return OptionalInt.of(sequence);
    }

    static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        LocalPlayer player = event.getPlayer();
        STATE.onLogin(player.getUUID(), dimensionId(player.level()));
    }

    static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        STATE.onLogout();
    }

    /** Respawn or dimension change: the client has a new player and possibly a new level. */
    static void onClone(ClientPlayerNetworkEvent.Clone event) {
        STATE.onDimension(dimensionId(event.getNewPlayer().level()));
    }

    /** Whether {@code connection} is the current game connection; there is none after logout. */
    private static boolean isCurrent(Connection connection) {
        ClientPacketListener current = Minecraft.getInstance().getConnection();
        return ClientFieldState.isCurrentSession(connection, current == null ? null : current.getConnection());
    }

    /** Brings the model's player and dimension in line with the game before a field list is applied. */
    private static void syncWithGame() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            STATE.onLocalPlayer(mc.player.getUUID());
        }
        if (mc.level != null) {
            STATE.onDimension(dimensionId(mc.level));
        }
    }

    private static ClientFieldState.Position centreOf(ClientLevel level, FieldStates.Entry entry) {
        Entity owner = level.getEntity(entry.entityId());
        if (owner == null || !entry.owner().equals(owner.getUUID())) {
            return null;
        }
        Entity root = owner.getRootVehicle();
        return new ClientFieldState.Position(root.getX(), root.getY(), root.getZ());
    }

    private static String dimensionId(Level level) {
        return level.dimension().identifier().toString();
    }
}
