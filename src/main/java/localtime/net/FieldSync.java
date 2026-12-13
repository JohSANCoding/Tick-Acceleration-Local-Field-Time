package localtime.net;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.FieldManager;
import localtime.field.FieldRegistry;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Tells clients about field state and server settings (Local-Time.md, page 5: "Sync tracking clients on join and
 * changes"; DECISIONS.md, "W2 (controls and sync)").
 *
 * <p><b>Field state.</b> Each player is sent the {@link FieldStates} of the dimension they are in:
 * <ul>
 *   <li>on login, on arrival in another dimension and after respawn, to that player at once;</li>
 *   <li>whenever a dimension's set of fields changes for any reason, to every player in that dimension. The
 *       {@link FieldManager} reports every change of its registry through
 *       {@link FieldManager#addChangeListener}: activation, rate change, deactivation, the lifetime drops (death,
 *       disconnect, dimension change, respawn) and the snapshot-time drops. Changes are coalesced: the dimension is
 *       marked, and at the level's next {@link LevelTickEvent.Pre}, at {@link EventPriority#HIGH} and therefore after
 *       the snapshot built at {@code HIGHEST} (DECISIONS.md, D19), one message is sent per marked dimension. A
 *       snapshot-time drop made by that very snapshot is included in the same message.</li>
 * </ul>
 * A message lists the fields the registry holds for that dimension at the time it is built, minus any whose owner is
 * no longer present, alive and in that level (such a field is about to be dropped by the next snapshot, which will
 * send another message). After a server-initiated drop no client keeps the field for longer than one server tick.
 *
 * <p><b>Settings.</b> {@link ServerSettings} (radius and usable rates) are sent to a player on login and to every
 * player whenever the server config is loaded or reloaded. A reload also re-sends every dimension that has fields,
 * because the radius in each entry may have changed.
 *
 * <p><b>Sending.</b> {@link #send} sends only over a connection that has negotiated LocalTime's channel; anything
 * else is skipped. Every real client has (the payloads are required), so in practice this only skips the mock
 * players of GameTests, whose connections never negotiate channels and to which NeoForge would refuse to send.
 *
 * <p>Server thread only.
 */
public final class FieldSync {
    /** Dimensions whose field set changed since their last message. */
    private static final Set<ResourceKey<Level>> DIRTY = new HashSet<>();

    private FieldSync() {
    }

    /** The current field state of {@code level}, as sent to its players. */
    public static FieldStates stateOf(ServerLevel level) {
        List<FieldStates.Entry> entries = new ArrayList<>();
        MinecraftServer server = level.getServer();
        FieldManager manager = FieldManager.get(server);
        if (manager != null) {
            int radius = ServerConfig.radius();
            for (FieldRegistry.ActiveField<ResourceKey<Level>> field : manager.activeIn(level.dimension())) {
                ServerPlayer owner = server.getPlayerList().getPlayer(field.owner());
                if (owner == null || owner.isRemoved() || !owner.isAlive() || owner.serverLevel() != level) {
                    continue; // will be dropped by the next snapshot, which sends again
                }
                entries.add(new FieldStates.Entry(field.owner(), owner.getId(), field.rateQuarters(), radius));
            }
        }
        return new FieldStates(level.dimension().location().toString(), entries);
    }

    /** The server's current settings. Requires the server config to be loaded. */
    public static ServerSettings settings() {
        return new ServerSettings(ServerConfig.radius(), ServerConfig.usableRates());
    }

    /** True when {@code dimension} has a change not yet sent to its players. For tests and diagnostics. */
    public static boolean isPending(ResourceKey<Level> dimension) {
        return DIRTY.contains(dimension);
    }

    /**
     * Sends {@code payload} to {@code player} if the player's connection has negotiated it; returns whether it was
     * sent. See the class comment.
     */
    public static boolean send(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection == null || !player.connection.hasChannel(payload)) {
            return false;
        }
        player.connection.send(payload);
        return true;
    }

    /** Sends {@code level}'s field state to every player in it. */
    static void broadcast(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        Payloads.Fields payload = new Payloads.Fields(stateOf(level));
        for (int i = 0; i < players.size(); i++) {
            send(players.get(i), payload);
        }
    }

    private static void sendStateTo(ServerPlayer player) {
        send(player, new Payloads.Fields(stateOf(player.serverLevel())));
    }

    /** Called on the server thread after the server config was loaded or reloaded. */
    static void onServerConfigChanged(MinecraftServer server) {
        if (!server.isSameThread() || FieldManager.get(server) == null) {
            return; // server stopping or stopped
        }
        Payloads.Settings payload = new Payloads.Settings(settings());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            send(player, payload);
        }
        FieldManager manager = FieldManager.get(server);
        for (ServerLevel level : server.getAllLevels()) {
            if (!manager.activeIn(level.dimension()).isEmpty()) {
                DIRTY.add(level.dimension());
            }
        }
    }

    /** Registers the game-bus listeners. Called once from {@link Network#register}. */
    static void registerEvents() {
        // Lower than FieldManager's listener (normal priority), which creates the manager.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, ServerAboutToStartEvent.class, FieldSync::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> DIRTY.clear());
        // Lower than HIGHEST: runs after FieldManager has built this level's snapshot for this tick (D19).
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, LevelTickEvent.Pre.class, FieldSync::onLevelTickPre);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, FieldSync::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, FieldSync::onArrival);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, FieldSync::onArrival);
    }

    private static void onServerAboutToStart(ServerAboutToStartEvent event) {
        DIRTY.clear();
        FieldManager manager = FieldManager.get(event.getServer());
        if (manager == null) {
            LocalTime.LOGGER.error("No field manager at server start; field state will not be sent to clients");
            return;
        }
        manager.addChangeListener(DIRTY::add);
    }

    private static void onLevelTickPre(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level && !DIRTY.isEmpty() && DIRTY.remove(level.dimension())) {
            broadcast(level);
        }
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            send(player, new Payloads.Settings(settings()));
            sendStateTo(player);
        }
    }

    /** Dimension change or respawn: the player is now in {@code player.serverLevel()}. */
    private static void onArrival(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendStateTo(player);
        }
    }
}
