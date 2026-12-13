package localtime.gametest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import localtime.LocalTime;
import localtime.gametest.support.Cancellations;
import localtime.gametest.support.FirstError;
import localtime.step.LevelStepper;
import net.minecraft.gametest.framework.GameTestAssertException;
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
 * <li>{@link #everyDespawnCheck} runs a task at each {@link MobDespawnEvent} of one entity, that is inside vanilla's
 * per-entity body before its vehicle check.</li>
 * <li>A {@link DispatchLog} logs every step {@code LevelStepper}'s dispatch rule allows to a watched entity, with its
 * round (the observer is installed on first use and stays; it does nothing while no log is active).</li>
 * </ul>
 *
 * <p>A task that throws is stopped, the error is kept for {@link #takeError()} and logged, and the server keeps running.
 * Each task, recorder and log registered while a test's rig has set {@link #sendCancellationsTo} is cancelled in that
 * test's clean-up, also when the test timed out before the task completed; a task registration returns its handle.
 */
final class TickProbe {
    private static boolean registered;
    private static final List<Recorder> RECORDERS = new ArrayList<>();
    private static final List<Task> TASKS = new ArrayList<>();
    private static final FirstError ERROR = new FirstError();
    private static final Cancellations CANCELLATIONS = new Cancellations();

    private TickProbe() {
    }

    /** Sends the cancellation of every later task, recorder and log to {@code sink} (the running test's clean-up). */
    static void sendCancellationsTo(Consumer<Runnable> sink) {
        CANCELLATIONS.sendTo(sink);
    }

    static void stopSendingCancellationsTo(Consumer<Runnable> sink) {
        CANCELLATIONS.stopSendingTo(sink);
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
    private static final List<EntityTask> DESPAWN_TASKS = new ArrayList<>();
    private static final List<DispatchLog> DISPATCH_LOGS = new ArrayList<>();

    /** One step the dispatch rule allowed: the level's game time, the entity and the round. */
    record Dispatch(long gameTime, Entity entity, int round) {
    }

    /**
     * Logs, for a set of watched entities, every step {@link LevelStepper}'s dispatch rule allows (through
     * {@link LevelStepper#setDispatchObserver}), with its round.
     */
    static final class DispatchLog {
        private final Set<Entity> watched = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Dispatch> dispatches = new ArrayList<>();

        DispatchLog(Entity... entities) {
            Collections.addAll(watched, entities);
        }

        /** The rounds in which {@code e} was allowed a step, in order, over the whole log. */
        List<Integer> rounds(Entity e) {
            List<Integer> r = new ArrayList<>();
            for (Dispatch d : dispatches) {
                if (d.entity() == e) {
                    r.add(d.round());
                }
            }
            return r;
        }

        /** The rounds in which {@code e} was allowed a step during game time {@code gameTime}, in order. */
        List<Integer> rounds(Entity e, long gameTime) {
            List<Integer> r = new ArrayList<>();
            for (Dispatch d : dispatches) {
                if (d.entity() == e && d.gameTime() == gameTime) {
                    r.add(d.round());
                }
            }
            return r;
        }

        void stop() {
            DISPATCH_LOGS.remove(this);
        }
    }

    /** Starts logging the allowed steps of {@code entities}. */
    static DispatchLog dispatches(Entity... entities) {
        register();
        DispatchLog log = new DispatchLog(entities);
        DISPATCH_LOGS.add(log);
        CANCELLATIONS.register(log::stop);
        return log;
    }

    /**
     * Runs {@code body} at each {@link MobDespawnEvent} of {@code entity} (posted by {@code Mob.checkDespawn}, inside
     * vanilla's per-entity body, before its vehicle check) until it returns true.
     */
    static Runnable everyDespawnCheck(Entity entity, BooleanSupplier body) {
        register();
        EntityTask task = new EntityTask(entity, false, body);
        DESPAWN_TASKS.add(task);
        return CANCELLATIONS.register(() -> DESPAWN_TASKS.removeIf(t -> t == task));
    }

    /**
     * Runs {@code body} at each {@link EntityTickEvent.Pre} ({@code post == false}) or {@link EntityTickEvent.Post} of
     * {@code entity} (one per real tick of it, as a root or as a passenger) until it returns true. A body that throws is
     * stopped and its error kept for {@link #takeError()}.
     */
    static Runnable everyEntityTick(Entity entity, boolean post, BooleanSupplier body) {
        register();
        EntityTask task = new EntityTask(entity, post, body);
        ENTITY_TASKS.add(task);
        return CANCELLATIONS.register(() -> ENTITY_TASKS.removeIf(t -> t == task));
    }

    static Recorder record(Entity... entities) {
        register();
        Recorder r = new Recorder(entities);
        RECORDERS.add(r);
        CANCELLATIONS.register(r::stop);
        return r;
    }

    /** Runs {@code body} at the start ({@code post == false}) or end of each tick of {@code level} until it returns true. */
    static Runnable everyLevelTick(ServerLevel level, boolean post, BooleanSupplier body) {
        register();
        Task task = new Task(level, post, body);
        TASKS.add(task);
        return CANCELLATIONS.register(() -> TASKS.removeIf(t -> t == task));
    }

    /** The first error thrown by a task since the last call, or {@code null}. */
    static Throwable takeError() {
        return ERROR.take();
    }

    /** The first error thrown by a task and not yet taken, or {@code null}; leaves it in place. */
    static Throwable peekError() {
        return ERROR.peek();
    }

    /** Fails with the first error a task threw since the last call, if there was one. */
    static void assertNoError() {
        Throwable e = takeError();
        if (e != null) {
            throw new GameTestAssertException("probe failed: " + e);
        }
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
        LevelStepper.setDispatchObserver(TickProbe::onDispatch);
    }

    private record DispatchTask(Entity entity, IntPredicate body) {
    }

    private static final List<DispatchTask> DISPATCH_TASKS = new ArrayList<>();

    /**
     * Runs {@code body} with the round at each step {@link LevelStepper}'s dispatch rule allows {@code entity} (before
     * that step runs), until it returns true. A body that throws is stopped and its error kept for {@link #takeError()}.
     */
    static Runnable everyDispatch(Entity entity, IntPredicate body) {
        register();
        DispatchTask task = new DispatchTask(entity, body);
        DISPATCH_TASKS.add(task);
        return CANCELLATIONS.register(() -> DISPATCH_TASKS.removeIf(t -> t == task));
    }

    private static void onDispatch(Entity entity, int round) {
        if (!DISPATCH_TASKS.isEmpty()) {
            for (DispatchTask t : List.copyOf(DISPATCH_TASKS)) {
                if (t.entity() != entity) {
                    continue;
                }
                boolean done;
                try {
                    done = t.body().test(round);
                } catch (RuntimeException | Error e) {
                    LocalTime.LOGGER.error("LocalTime GameTest dispatch probe task failed", e);
                    ERROR.record(e);
                    done = true;
                }
                if (done) {
                    DISPATCH_TASKS.remove(t);
                }
            }
        }
        if (DISPATCH_LOGS.isEmpty()) {
            return;
        }
        for (DispatchLog log : DISPATCH_LOGS) {
            if (log.watched.contains(entity)) {
                log.dispatches.add(new Dispatch(entity.level().getGameTime(), entity, round));
            }
        }
    }

    private static void runEntityTasks(Entity entity, boolean post) {
        runTasks(ENTITY_TASKS, entity, post);
    }

    private static void runTasks(List<EntityTask> tasks, Entity entity, boolean post) {
        if (tasks.isEmpty()) {
            return;
        }
        for (EntityTask t : List.copyOf(tasks)) {
            if (t.post() != post || t.entity() != entity) {
                continue;
            }
            boolean done;
            try {
                done = t.body().getAsBoolean();
            } catch (RuntimeException | Error e) {
                LocalTime.LOGGER.error("LocalTime GameTest entity probe task failed", e);
                ERROR.record(e);
                done = true;
            }
            if (done) {
                tasks.remove(t);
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
        runTasks(DESPAWN_TASKS, event.getEntity(), false);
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
                ERROR.record(e);
                done = true;
            }
            if (done) {
                TASKS.remove(t);
            }
        }
    }
}
