package localtime.client;

import java.util.List;
import java.util.OptionalInt;
import localtime.field.Field;
import localtime.net.ClientboundHandler;
import localtime.net.FieldReply;
import localtime.net.FieldRequest;
import localtime.net.FieldStates;
import localtime.net.Payloads;
import localtime.net.ServerSettings;
import localtime.rate.Rates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * Client-side entry point for field state: the game's {@link ClientFieldState}, kept up to date from the server's
 * messages and the client's connection events, and the queries and request sending that controls and HUD use.
 * Client only; call from the client main thread.
 */
public final class ClientFields {
    private static final ClientFieldState STATE = new ClientFieldState();

    /**
     * Applies the server's messages; installed with {@code Network.setClientHandler} by {@link LocalTimeClient}. A
     * message whose connection is not the client's current one (a callback queued before logout and run after it, or
     * after the next login) is dropped, so it cannot write into another session's state.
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

    /** The state model. */
    public static ClientFieldState state() {
        return STATE;
    }

    /** Whether the local player's own field is on. */
    public static boolean isOwnFieldActive() {
        return STATE.isOwnFieldActive();
    }

    /** The local player's own field's rate in quarter-steps, or 0 when it is off. */
    public static int ownRateQuarters() {
        return STATE.ownRateQuarters();
    }

    /** The server's usable preset rates in quarter-steps, in order; may be empty (D11). */
    public static List<Integer> usableRates() {
        return STATE.usableRates();
    }

    /** The server's field radius in blocks, or 0 before the settings have arrived. */
    public static int radius() {
        return STATE.radius();
    }

    /**
     * The field that governs the local player, found exactly as the server does: at the feet of the local player's
     * root vehicle, among the current dimension's fields centred at their owners' root vehicles. {@code null} when
     * none does or there is no player. It may be another player's field.
     */
    public static Field effectiveFieldHere() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            return null;
        }
        Entity root = player.getRootVehicle();
        return STATE.effectiveFieldAt(root.getX(), root.getY(), root.getZ(), entry -> centreOf(level, entry));
    }

    /**
     * The current dimension's fields as last sent, centred at their owners' root vehicles where the client tracks
     * them; empty when there is no level. Includes the local player's own entry as the list has it.
     */
    public static List<Field> locatedFields() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return List.of();
        }
        return STATE.located(entry -> centreOf(level, entry));
    }

    /** The rate in quarter-steps at the local player: the governing field's, or normal (4). */
    public static int effectiveRateHere() {
        Field f = effectiveFieldHere();
        return f == null ? Rates.NORMAL : f.rateQuarters();
    }

    /**
     * Sends a field request with the next sequence number. {@code on} with {@code rateQuarters} (a usable rate, 1 to
     * 2048) turns the field on or changes its rate; {@code on == false} turns it off and ignores
     * {@code rateQuarters}. Returns the sequence number sent, or empty if there is no connection that can carry it.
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

    /**
     * Whether {@code connection} is the client's current game connection: the connection of
     * {@code Minecraft.getConnection()}, which is the local player's packet listener and is {@code null} when there is
     * no player (after logout). Each login creates a new {@link Connection}.
     */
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
        return level.dimension().location().toString();
    }
}
