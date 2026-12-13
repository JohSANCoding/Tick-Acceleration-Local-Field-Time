package localtime.field;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.step.LevelStepper;
import localtime.step.PlayerStepper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Connects the pure {@link FieldRegistry} to a running server and publishes one {@link FieldIndex} per level per
 * server tick.
 *
 * <p><b>Lifetime of this object.</b> One instance belongs to one running server. It is created on
 * {@link ServerAboutToStartEvent} and cleared and dropped on {@link ServerStoppingEvent} / {@link ServerStoppedEvent},
 * so nothing carries over between worlds in single-player.
 *
 * <p><b>Lifetime of a field</b> (Local-Time.md, page 2, "Lifetime"). An owner's field is cleared on death,
 * disconnect, dimension transfer and respawn, and every field is cleared on server stop. In addition, when a level's
 * snapshot is built, a field is dropped if its owner is no longer present and alive in that level, its owner's
 * authority has been revoked, or its rate is no longer usable (for example after a config reload lowered
 * {@code maxRate}).
 *
 * <p><b>Snapshot</b> (page 2, "At each server tick, snapshot centers and rates by dimension"). At the start of each
 * level's tick ({@link LevelTickEvent.Pre}) the index for that level is rebuilt from the registry: the centre is the
 * feet position of the owner's root vehicle (the owner's own position when not mounted) and the radius is
 * {@link ServerConfig#radius()}. The index is then fixed for the rest of that level's tick. A level with no fields
 * gets {@link FieldIndex#EMPTY} without allocating. Building an index reads entity positions only and never loads a
 * chunk.
 *
 * <p><b>Snapshot ordering.</b> The snapshot is built by a {@link LevelTickEvent.Pre} listener registered at
 * {@link EventPriority#HIGHEST}. Rule for future code: anything that needs the current tick's index during
 * {@link LevelTickEvent.Pre} must not rely on listener order (other mods may also listen at {@code HIGHEST}). It
 * must either be invoked from this same callback after the snapshot is built, or run at a lower priority than
 * {@code HIGHEST}. Entity stepping follows the first option: {@link LevelStepper#beginTick} is called from this
 * callback right after the level's snapshot, and so does player stepping ({@link PlayerStepper#beginTick}, right after
 * it).
 *
 * <p>All methods are for the server thread.
 */
public final class FieldManager {
    private static volatile FieldManager current;

    private final MinecraftServer server;
    private final FieldRegistry<ResourceKey<Level>> registry = new FieldRegistry<>();
    private final Map<ServerLevel, FieldIndex> indices = new IdentityHashMap<>();

    private FieldManager(MinecraftServer server) {
        this.server = server;
    }

    /** Registers the game-bus listeners. Called once from the mod constructor. */
    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(ServerAboutToStartEvent.class, FieldManager::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, FieldManager::onServerStopping);
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, FieldManager::onServerStopped);
        // Highest priority: the snapshot must exist before any other listener of this level's tick reads it.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, LevelTickEvent.Pre.class, FieldManager::onLevelTickPre);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, FieldManager::onPlayerEvent);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, FieldManager::onPlayerEvent);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, FieldManager::onPlayerEvent);
        // Lowest priority and not receiving cancelled events: a death another mod cancels is not a death.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LivingDeathEvent.class, FieldManager::onLivingDeath);
    }

    /** The manager of {@code server}, or {@code null} if that server is not running (or not started yet). */
    public static FieldManager get(MinecraftServer server) {
        FieldManager m = current;
        return m != null && m.server == server ? m : null;
    }

    /**
     * The field index of {@code level} for the current server tick: built at the start of the level's tick and
     * unchanged until the next one. {@link FieldIndex#EMPTY} when no field is active there or no server is running.
     * Does not allocate.
     */
    public static FieldIndex indexFor(ServerLevel level) {
        FieldManager m = current;
        if (m == null || m.server != level.getServer()) {
            return FieldIndex.EMPTY;
        }
        return m.index(level);
    }

    /** This server's index for {@code level}; {@link FieldIndex#EMPTY} if none has been built. Does not allocate. */
    public FieldIndex index(ServerLevel level) {
        return indices.getOrDefault(level, FieldIndex.EMPTY);
    }

    /**
     * Activates {@code player}'s field in the player's current dimension at {@code rateQuarters}, or changes the
     * rate of the field already active there. Checks, in order: authority, rate (membership in
     * {@link ServerConfig#usableRates()}), per-dimension limit. The new state appears in the index at the start of
     * the level's next tick.
     */
    public ActivationResult activate(ServerPlayer player, int rateQuarters) {
        if (!isAuthorised(player)) {
            return ActivationResult.REJECTED_NOT_AUTHORISED;
        }
        return registry.activate(player.getUUID(), player.level().dimension(), rateQuarters,
                ServerConfig.maxFieldsPerDimension(), ServerConfig::isAllowed);
    }

    /** Turns off {@code player}'s field. Always allowed, whatever the player's authority. Returns true if one was on. */
    public boolean deactivate(ServerPlayer player) {
        return deactivate(player.getUUID());
    }

    /** Turns off the field of {@code owner}. Always succeeds; returns true if one was on. */
    public boolean deactivate(UUID owner) {
        return registry.deactivate(owner);
    }

    /** The owner's active field (dimension and rate), or {@code null}. */
    public FieldRegistry.ActiveField<ResourceKey<Level>> activeField(UUID owner) {
        return registry.get(owner);
    }

    /**
     * Whether {@code player} may activate a field: always when {@code requireOperator} is false; otherwise only the
     * single-player owner or a server operator (Local-Time.md, page 2, "Authority").
     *
     * <p>"Operator" means exactly what vanilla's {@code PlayerList.isOp} means: a player in the ops list, the
     * single-player owner when commands are allowed, or any player while {@code PlayerList}'s
     * "allow commands for all players" flag is set. {@code IntegratedServer.publishServer} sets that flag when a
     * world is opened to LAN with cheats enabled, so on such a world <b>every</b> player is an operator and may
     * activate a field. This is deliberate: the host who enables cheats has given every player operator-level command
     * access, and LocalTime follows that. Clearing the flag drops their fields at the next snapshot.
     */
    public boolean isAuthorised(ServerPlayer player) {
        if (!ServerConfig.REQUIRE_OPERATOR.get()) {
            return true;
        }
        GameProfile profile = player.getGameProfile();
        return server.isSingleplayerOwner(profile) || server.getPlayerList().isOp(profile);
    }

    /** Rebuilds {@code level}'s index from the registry. Called at the start of each level tick. */
    void snapshot(ServerLevel level) {
        ResourceKey<Level> dimension = level.dimension();
        if (!registry.hasAnyIn(dimension)) {
            indices.put(level, FieldIndex.EMPTY); // existing key: no allocation
            return;
        }
        int radius = ServerConfig.radius();
        List<Field> fields = new ArrayList<>();
        for (FieldRegistry.ActiveField<ResourceKey<Level>> active : registry.activeIn(dimension)) {
            ServerPlayer owner = server.getPlayerList().getPlayer(active.owner());
            String dropReason = dropReason(owner, level, active.rateQuarters());
            if (dropReason != null) {
                registry.deactivate(active.owner());
                LocalTime.LOGGER.debug("Dropped field of {} in {}: {}", active.owner(), dimension.location(), dropReason);
                continue;
            }
            Entity root = owner.getRootVehicle();
            fields.add(new Field(active.owner(), root.getX(), root.getY(), root.getZ(), radius, active.rateQuarters()));
        }
        indices.put(level, fields.isEmpty() ? FieldIndex.EMPTY : FieldIndex.of(fields));
    }

    private String dropReason(ServerPlayer owner, ServerLevel level, int rateQuarters) {
        if (owner == null || owner.isRemoved()) {
            return "owner not present";
        }
        if (!owner.isAlive()) {
            return "owner not alive";
        }
        if (owner.serverLevel() != level) {
            return "owner not in this dimension";
        }
        if (!isAuthorised(owner)) {
            return "authority revoked";
        }
        if (!ServerConfig.isAllowed(rateQuarters)) {
            return "rate no longer usable";
        }
        Entity root = owner.getRootVehicle();
        if (!Double.isFinite(root.getX()) || !Double.isFinite(root.getY()) || !Double.isFinite(root.getZ())) {
            return "centre not finite";
        }
        return null;
    }

    private void clear() {
        registry.clear();
        indices.clear();
    }

    private static void onServerAboutToStart(ServerAboutToStartEvent event) {
        FieldManager previous = current;
        if (previous != null) {
            previous.clear(); // defensive: a previous server that never reported stopping
        }
        current = new FieldManager(event.getServer());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        FieldManager m = get(event.getServer());
        if (m != null) {
            m.clear();
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        FieldManager m = get(event.getServer());
        if (m != null) {
            m.clear();
            current = null;
        }
    }

    private static void onLevelTickPre(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level) {
            FieldManager m = get(level.getServer());
            FieldIndex index = FieldIndex.EMPTY;
            if (m != null) {
                m.snapshot(level);
                index = m.index(level);
            }
            // D19: work that needs this tick's index is started here, after the snapshot, never by listener order.
            LevelStepper.beginTick(level, index);
            PlayerStepper.beginTick(level, index);
        }
    }

    private static void onPlayerEvent(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FieldManager m = get(player.server);
            if (m != null) {
                m.deactivate(player.getUUID());
            }
        }
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FieldManager m = get(player.server);
            if (m != null) {
                m.deactivate(player.getUUID());
            }
        }
    }
}
