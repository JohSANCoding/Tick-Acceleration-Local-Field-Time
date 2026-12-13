package localtime.gametest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import localtime.LocalTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Test-only observers on the game bus, for the entity stepping GameTests. The listeners are registered on first use
 * (only when a GameTest runs) and do nothing while no recorder or task is active.
 *
 * <ul>
 * <li>A {@link Recorder} logs, for a set of watched entities, every {@link EntityTickEvent.Pre} (fired by
 * {@code ServerLevel.tickNonPassenger} for a root and by NeoForge's {@code Entity.rideTick} for a passenger, once per
 * real tick) with the level's game time, and counts every
 * {@link MobDespawnEvent} (fired by each {@code Mob.checkDespawn}).</li>
 * <li>{@link #everyLevelTick} runs a task at the start ({@code LevelTickEvent.Pre}, normal priority, so after the
 * field snapshot) or end ({@code LevelTickEvent.Post}) of each tick of one level until it returns true. These run even
 * while the server is frozen, when the GameTest ticker itself does not.</li>
 * <li>{@link #everyEntityTick} runs a task at each {@link EntityTickEvent.Pre} or {@link EntityTickEvent.Post} of one
 * entity until it returns true, so a test can act in the middle of a level tick (between two entities' turns, or
 * during a given round of an entity).</li>
 * </ul>
 *
 * <p>A task that throws is stopped, the error is kept for {@link #takeError()} and logged, and the server keeps running.
 */
final class TickProbe {
    private static boolean registered;
    private static final List<Recorder> RECORDERS = new ArrayList<>();
    private static final List<Task> TASKS = new ArrayList<>();
    private static Throwable error;

    private TickProbe() {
    }

    /** One tick event of a watched entity: the level's game time and the entity. */
    record Tick(long gameTime, Entity entity) {
    }

    static final class Recorder {
        private final Set<Entity> watched = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Tick> ticks = new ArrayList<>();
        final Map<Entity, Integer> despawnChecks = new IdentityHashMap<>();

        Recorder(Entity... entities) {
            Collections.addAll(watched, entities);
        }

        int despawnChecks(Entity e) {
            return despawnChecks.getOrDefault(e, 0);
        }

        void stop() {
            RECORDERS.remove(this);
        }
    }

    private record Task(ServerLevel level, boolean post, BooleanSupplier body) {
    }

    private record EntityTask(Entity entity, boolean post, BooleanSupplier body) {
    }

    private static final List<EntityTask> ENTITY_TASKS = new ArrayList<>();

    /**
     * Runs {@code body} at each {@link EntityTickEvent.Pre} ({@code post == false}) or {@link EntityTickEvent.Post} of
     * {@code entity} (one per real tick of it, as a root or as a passenger) until it returns true. A body that throws is
     * stopped and its error kept for {@link #takeError()}.
     */
    static void everyEntityTick(Entity entity, boolean post, BooleanSupplier body) {
        register();
        ENTITY_TASKS.add(new EntityTask(entity, post, body));
    }

    static Recorder record(Entity... entities) {
        register();
        Recorder r = new Recorder(entities);
        RECORDERS.add(r);
        return r;
    }

    /** Runs {@code body} at the start ({@code post == false}) or end of each tick of {@code level} until it returns true. */
    static void everyLevelTick(ServerLevel level, boolean post, BooleanSupplier body) {
        register();
        TASKS.add(new Task(level, post, body));
    }

    /** The first error thrown by a task since the last call, or {@code null}. */
    static Throwable takeError() {
        Throwable e = error;
        error = null;
        return e;
    }

    private static void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(EntityTickEvent.Pre.class, TickProbe::onEntityTick);
        NeoForge.EVENT_BUS.addListener(EntityTickEvent.Post.class, e -> runEntityTasks(e.getEntity(), true));
        NeoForge.EVENT_BUS.addListener(MobDespawnEvent.class, TickProbe::onDespawnCheck);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, LevelTickEvent.Pre.class, e -> onLevelTick(e, false));
        NeoForge.EVENT_BUS.addListener(LevelTickEvent.Post.class, e -> onLevelTick(e, true));
    }

    private static void runEntityTasks(Entity entity, boolean post) {
        if (ENTITY_TASKS.isEmpty()) {
            return;
        }
        for (EntityTask t : List.copyOf(ENTITY_TASKS)) {
            if (t.post() != post || t.entity() != entity) {
                continue;
            }
            boolean done;
            try {
                done = t.body().getAsBoolean();
            } catch (RuntimeException | Error e) {
                LocalTime.LOGGER.error("LocalTime GameTest entity probe task failed", e);
                if (error == null) {
                    error = e;
                }
                done = true;
            }
            if (done) {
                ENTITY_TASKS.remove(t);
            }
        }
    }

    private static void onEntityTick(EntityTickEvent.Pre event) {
        runEntityTasks(event.getEntity(), false);
        if (RECORDERS.isEmpty()) {
            return;
        }
        Entity e = event.getEntity();
        for (Recorder r : RECORDERS) {
            if (r.watched.contains(e)) {
                r.ticks.add(new Tick(e.level().getGameTime(), e));
            }
        }
    }

    private static void onDespawnCheck(MobDespawnEvent event) {
        if (RECORDERS.isEmpty()) {
            return;
        }
        Entity e = event.getEntity();
        for (Recorder r : RECORDERS) {
            if (r.watched.contains(e)) {
                r.despawnChecks.merge(e, 1, Integer::sum);
            }
        }
    }

    private static void onLevelTick(LevelTickEvent event, boolean post) {
        if (TASKS.isEmpty()) {
            return;
        }
        for (Task t : List.copyOf(TASKS)) {
            if (t.post() != post || t.level() != event.getLevel()) {
                continue;
            }
            boolean done;
            try {
                done = t.body().getAsBoolean();
            } catch (RuntimeException | Error e) {
                LocalTime.LOGGER.error("LocalTime GameTest probe task failed", e);
                if (error == null) {
                    error = e;
                }
                done = true;
            }
            if (done) {
                TASKS.remove(t);
            }
        }
    }
}
