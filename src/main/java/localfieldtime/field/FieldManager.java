package localfieldtime.field;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.rate.Rates;
import localfieldtime.rate.UsableRates;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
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
 * Connects the pure {@link FieldRegistry} to a running server: activation and authority, field lifetime, and one
 * {@link FieldIndex} per level built at the start of each level tick. One instance per running server, created on
 * {@link ServerAboutToStartEvent} and dropped when it stops, so nothing carries over between single-player worlds.
 * Code that needs this tick's index during {@link LevelTickEvent.Pre} is started from this class's callback after the
 * snapshot, never by listener order. Server thread only.
 */
public final class FieldManager {
    private static volatile FieldManager current;
    /** The stepping code's driver, registered once at mod start-up ({@link #registerEvents}). */
    private static volatile TickDriver driver;

    private final MinecraftServer server;
    private final FieldRegistry<ResourceKey<Level>> registry = new FieldRegistry<>();
    private final Map<ServerLevel, FieldIndex> indices = new IdentityHashMap<>();

    /** Told with the affected dimension whenever the registry's contents change. Server thread only. */
    private final List<ChangeListener> changeListeners = new ArrayList<>();
    /** Per level, the server tick count at which its index was last built (see {@link #effectiveTick}). */
    private final Reference2IntOpenHashMap<ServerLevel> snapshotTicks = new Reference2IntOpenHashMap<>();
    /** Per level, how often overload protection tripped there. */
    private final Reference2IntOpenHashMap<ServerLevel> overloadTrips = new Reference2IntOpenHashMap<>();
    /** Test hook: the overload budget in milliseconds to use instead of the config value; negative = none. */
    private static volatile int budgetOverrideMs = -1;

    private FieldManager(MinecraftServer server) {
        this.server = server;
        registry.setChangeListener(this::fireChanged); // change notification for client sync
    }

    /**
     * Registers the game-bus listeners and the stepping code's {@link TickDriver}, which this manager's level-tick
     * callback calls. Called once from the mod constructor, before any server starts.
     *
     * @throws NullPointerException if {@code tickDriver} is null; no listener is registered then
     */
    public static void registerEvents(TickDriver tickDriver) {
        driver = Objects.requireNonNull(tickDriver,
                "FieldManager.registerEvents needs the stepping code's TickDriver (LevelStepper.tickDriver())");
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
     * The field index of {@code level} for the current server tick, fixed until the level's next tick;
     * {@link FieldIndex#EMPTY} when no field is active there or no server is running. Does not allocate.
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
     * Activates {@code player}'s field in the player's dimension at {@code rateQuarters}, or changes its rate. Checks
     * authority, then that the player is alive (a dying player's field must not take a slot of the dimension limit),
     * then rate and limit in the registry. The change appears in the index at the level's next tick.
     */
    public ActivationResult activate(ServerPlayer player, int rateQuarters) {
        if (!isAuthorised(player)) {
            return ActivationResult.REJECTED_NOT_AUTHORISED;
        }
        if (!player.isAlive() || player.isDeadOrDying()) {
            return ActivationResult.REJECTED_NOT_ALIVE;
        }
        return registry.activate(player.getUUID(), player.level().dimension(), rateQuarters,
                ServerConfig.maxFieldsPerDimension(), ServerConfig::isAllowed);
    }

    /** Turns off {@code player}'s field, whatever the player's authority. Returns true if one was on. */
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

    // ---- Change notification, active fields per dimension, effective tick ----

    /** Receives the dimension whose set of active fields changed. */
    @FunctionalInterface
    public interface ChangeListener {
        void fieldsChanged(ResourceKey<Level> dimension);
    }

    /**
     * Adds a listener called with the affected dimension after every change of the active fields, whatever its cause
     * (request, death, logout, snapshot-time drop, overload, server stop). It runs synchronously inside the change,
     * possibly during a snapshot, so it must only record the dimension and must not activate or deactivate fields.
     */
    public void addChangeListener(ChangeListener listener) {
        changeListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a listener added with {@link #addChangeListener}. Returns true if it was registered. */
    public boolean removeChangeListener(ChangeListener listener) {
        return changeListeners.remove(listener);
    }

    private void fireChanged(ResourceKey<Level> dimension) {
        for (int i = 0; i < changeListeners.size(); i++) {
            changeListeners.get(i).fieldsChanged(dimension);
        }
    }

    /** A copy of the active fields registered in {@code dimension}, in activation order. */
    public List<FieldRegistry.ActiveField<ResourceKey<Level>>> activeIn(ResourceKey<Level> dimension) {
        return registry.activeIn(dimension);
    }

    /**
     * The first server tick whose index for {@code level} is built after this call, so a registry change made now
     * applies from it: {@code T + 1} if the level's index for the current tick {@code T} exists (or never did), else
     * {@code T}. Unsigned and wrapping, as {@link EffectiveTick#of}.
     */
    public long effectiveTick(ServerLevel level) {
        int now = server.getTickCount();
        boolean builtThisTick = !snapshotTicks.containsKey(level) || snapshotTicks.getInt(level) == now;
        return EffectiveTick.of(now, builtThisTick);
    }

    /**
     * Whether {@code player} may activate a field: always when {@code requireOperator} is false, otherwise the
     * single-player owner or an operator as vanilla's {@code PlayerList.isOp} decides. On a LAN world opened with
     * cheats that is every player, on purpose.
     */
    public boolean isAuthorised(ServerPlayer player) {
        if (!ServerConfig.REQUIRE_OPERATOR.get()) {
            return true;
        }
        NameAndId profile = player.nameAndId();
        return server.isSingleplayerOwner(profile) || server.getPlayerList().isOp(profile);
    }

    /**
     * Rebuilds {@code level}'s index at the start of its tick, centred on each owner's root vehicle, and drops a field
     * whose owner is absent, dead, elsewhere or no longer authorised, or whose rate is no longer usable.
     * Reads entity positions only; never loads a chunk.
     */
    void snapshot(ServerLevel level) {
        snapshotTicks.put(level, server.getTickCount()); // for effectiveTick; no allocation for a known level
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
                LocalFieldTime.LOGGER.debug("Dropped field of {} in {}: {}", active.owner(), dimension.identifier(),
                        dropReason);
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
        if (owner.level() != level) {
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

    // ---- Overload protection ----

    /**
     * Feeds the level's overload window with its previous tick's extra-round time and, if that trips it, slows each
     * fast field there to the next lower fast preset by the same path as a player's own rate change, or switches it
     * off where there is none; slow fields are left alone. Tells each affected owner and logs a warning. Runs before
     * the index is built, so the tripping tick has finished its rounds and this tick's index has the new rates.
     */
    private void checkOverload(ServerLevel level) {
        int override = budgetOverrideMs;
        int budgetMs = override >= 0 ? override : ServerConfig.overloadBudgetMs();
        long average = driver.checkOverload(level, budgetMs * 1_000_000L);
        if (average < 0) {
            return;
        }
        ResourceKey<Level> dimension = level.dimension();
        String averageMs = driver.millisOneDecimal(average);
        String budget = Integer.toString(budgetMs);
        overloadTrips.addTo(level, 1);
        List<Integer> usable = ServerConfig.usableRates();
        int slowed = 0;
        int switchedOff = 0;
        for (FieldRegistry.ActiveField<ResourceKey<Level>> field : registry.activeIn(dimension)) {
            if (field.rateQuarters() <= Rates.NORMAL) {
                continue; // a slow field runs no extra rounds
            }
            ServerPlayer owner = server.getPlayerList().getPlayer(field.owner());
            OptionalInt lower = UsableRates.nextLowerFast(usable, field.rateQuarters());
            // Only an owner in this level: activate() in another dimension would move the field, not change its rate.
            if (owner != null && owner.level() == level && lower.isPresent()
                    && activate(owner, lower.getAsInt()) == ActivationResult.RATE_CHANGED) {
                slowed++;
                owner.sendSystemMessage(driver.overloadSlowedMessage(averageMs, budget,
                        Rates.plainText(lower.getAsInt())));
                continue;
            }
            deactivate(field.owner());
            switchedOff++;
            if (owner != null) {
                owner.sendSystemMessage(driver.overloadMessage(averageMs, budget));
            }
        }
        LocalFieldTime.LOGGER.warn("Local Field Time: overload in {}: the fields' extra steps took {} ms per tick"
                        + " on average over the last {} ticks (limit {} ms); fields slowed: {}, switched off: {}",
                dimension.identifier(), averageMs, driver.overloadWindow(), budget, slowed, switchedOff);
    }

    /** How often overload protection has tripped in {@code level} on this server. */
    public int overloadTrips(ServerLevel level) {
        return overloadTrips.getInt(level);
    }

    /**
     * Test hook: uses {@code budgetMs} instead of {@link ServerConfig#overloadBudgetMs()} (0 = off); a negative value
     * restores the config value.
     */
    public static void setOverloadBudgetForTests(int budgetMs) {
        budgetOverrideMs = budgetMs;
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
                if (driver.isActive(level) && m.registry.hasAnyIn(level.dimension())) {
                    m.checkOverload(level); // before this tick's index is built
                }
                m.snapshot(level);
                index = m.index(level);
            }
            // Work that needs this tick's index is started here, after the snapshot, never by listener order.
            driver.beginLevel(level, index);
            driver.beginPlayers(level, index);
        }
    }

    private static void onPlayerEvent(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FieldManager m = get(player.level().getServer());
            if (m != null) {
                m.deactivate(player.getUUID());
            }
        }
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FieldManager m = get(player.level().getServer());
            if (m != null) {
                m.deactivate(player.getUUID());
            }
        }
    }
}
