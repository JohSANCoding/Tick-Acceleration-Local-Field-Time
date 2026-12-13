package localfieldtime.net;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.FieldManager;
import localfieldtime.field.FieldRegistry;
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
 * Sends each player the {@link FieldStates} of their dimension on login, dimension change and respawn, and to everyone
 * there after any change, coalesced per dimension and sent at the level's next tick after the snapshot (so a drop made
 * by that snapshot is included). {@link ServerSettings} go out on login and on every config load or reload, which also
 * re-sends every dimension with fields. Server thread only.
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
     * Sends {@code payload} if the player's connection has negotiated it; returns whether it was sent. Every real
     * client has (the payloads are required); GameTest mock players have not, and NeoForge would refuse them.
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
        // Lower than HIGHEST: runs after FieldManager has built this level's snapshot for this tick.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, LevelTickEvent.Pre.class, FieldSync::onLevelTickPre);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, FieldSync::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, FieldSync::onArrival);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, FieldSync::onArrival);
    }

    private static void onServerAboutToStart(ServerAboutToStartEvent event) {
        DIRTY.clear();
        FieldManager manager = FieldManager.get(event.getServer());
        if (manager == null) {
            LocalFieldTime.LOGGER.error("No field manager at server start; field state will not be sent to clients");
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
