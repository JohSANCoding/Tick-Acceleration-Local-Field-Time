package localtime.step;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import localtime.LocalTime;
import localtime.clock.StepClock;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The Minecraft-side bridge that steps non-player entities of one {@link ServerLevel} on their local clocks
 * (Local-Time.md, pages 2 and 3). The round logic itself is in the pure {@link RoundScheduler}.
 *
 * <p><b>Lifetime.</b> A level has a stepper only while its field index is non-empty. {@link #beginTick} is called once
 * per level tick from {@link FieldManager}'s own {@code LevelTickEvent.Pre} callback, right after that tick's index is
 * built (DECISIONS.md, D19), before anything in the level's tick can move an entity. When the index is empty the
 * level's stepper is dropped together with every cached phase, and the hooks in {@code ServerLevelMixin} see
 * {@code null} and leave vanilla untouched (one null check per level tick and per passenger tick, nothing else).
 *
 * <p>Each tick has three stages: plan at the snapshot, commit when eligible, guard every dispatch.
 *
 * <p><b>1. Plan at the snapshot</b> ({@link #beginTick}). The level's entity tick list is walked once. Every entity
 * that is a root at that moment (no vehicle) is resolved against the index at its feet ({@link FieldIndex#resolve}). If
 * a field covers it, that field's rate is recorded for the root and for every passenger at any depth: the group's
 * <em>assignment</em> for the whole tick (page 2: "A target keeps its assigned rate for that tick. Crossing an edge
 * changes its rate next tick."). Groups with a player anywhere in them get no assignment (players are excluded in unit
 * W1b; unit W3 replaces this). The assignment map is sparse: no entry means ordinary, one vanilla step. An entity that
 * joins the level after the snapshot has no entry, so it is ordinary for that tick (page 3, item 2).
 *
 * <p>At the same moment stale phases are dropped. A phase belongs to the clock of a root group: the stored phase of an
 * entity is dropped unless, at this snapshot, it is the root of an assigned group. That covers final exit, exit while
 * riding, entities that are now passengers and groups a player has joined. One exception: an entity that is not in
 * the tick list at all (its chunk is not entity-ticking) is not ticked by anyone, so, like a frozen entity, it keeps
 * its phase until it is ticked again. Phases are kept in memory only (never saved), carried across ticks and rate
 * changes, and also released when the entity leaves the level ({@link EntityLeaveLevelEvent}: removal, unload,
 * dimension change) or when the level's index becomes empty.
 *
 * <p><b>2. Commit when eligible</b> (round one). {@code ServerLevelMixin} replaces the consumer that
 * {@code ServerLevel.tick} passes to {@code EntityTickList.forEach} with {@link #roundOne}. The first time round one
 * reaches a member of a group whose current root has an assignment, the root's steps for this tick are decided, once,
 * and only if the root is eligible: in the level's tick list, in this level, not frozen by the tick-rate manager,
 * inside entity-ticking range (the ticket lookup vanilla's loop uses, which never loads a chunk), and with no player in
 * its group now. An ineligible root's phase is not touched, it is not queued, and vanilla's own body runs for the
 * entity. For an eligible root the clock is advanced with the assigned rate and the earned step count becomes the
 * <em>entitlement</em> of the root and of each current member of its group that has an assignment. A root without an
 * assignment is ordinary: vanilla's body runs and no map is written.
 *
 * <p>For each entity vanilla visits, round one then either calls vanilla's own per-entity body (the discard rule, the
 * frozen check, {@code checkDespawn}, the ticking-range and vehicle checks and
 * {@code guardEntityTick(this::tickNonPassenger, entity)}, with vanilla's profiler scopes) at the entity's vanilla
 * position, or, for an entity entitled to no step this tick, skips it. Roots entitled to two or more steps are added
 * to the scheduler's entity group in that same order.
 *
 * <p><b>3. Guard every dispatch.</b> Round {@code r} is 1 during vanilla's entity loop and {@code r} during extra round
 * {@code r} ({@link RoundScheduler#currentRound()}). For every entity with an entitlement, the last round in which it
 * stepped is recorded. In round one, an entity entitled to 0 steps never ticks (as a root or as a passenger) and an
 * entitled entity never steps twice; everything else is vanilla. In round {@code r >= 2} only an entity entitled to at
 * least {@code r} steps that has not yet stepped in round {@code r} may step, as a root or as a passenger at any depth;
 * an entity with no entitlement (ordinary, excluded, or joined this tick) never steps in rounds 2 and up. Roots are
 * guarded by round one and by the recheck before each extra step; passengers by {@link #mayStepPassenger}, called from
 * the head of {@code ServerLevel.tickPassenger}. A vehicle that picks up a passenger during its own tick therefore
 * cannot give that passenger a second step in the round, or a step in a round it was never given.
 *
 * <p><b>Extra rounds</b> run from {@link #runExtraRounds()}, which the mixin calls right after
 * {@code tickBlockEntities()}: after both vanilla phases that step things, still inside the branch of
 * {@code ServerLevel.tick} that ticks entities. Each extra step of a root group calls the same vanilla per-entity body
 * again, first for each passenger entitled to this round (its despawn check; vanilla's body returns for a passenger
 * whose vehicle is valid) and then for the root (its despawn check and its tick, which ticks the passengers through
 * {@code tickPassenger}, guarded as above).
 *
 * <p>Server thread only.
 */
public final class LevelStepper {
    /** "No entry" in {@link #assigned} and {@link #entitled}. */
    private static final int NONE = -1;
    /** The round of vanilla's entity loop, and of any dispatch outside the extra rounds. */
    private static final int ROUND_ONE = 1;

    private final ServerLevel level;
    private final StepLevel access;
    private final RoundScheduler scheduler = new RoundScheduler();
    private final RoundScheduler.Group<Entity> entities;

    /** Phase (1 to 3) of each root entity inside a field; absent means 0. Never saved. */
    private final Reference2IntOpenHashMap<Entity> phases = new Reference2IntOpenHashMap<>();
    /** Rate in quarters assigned at this tick's snapshot, per member of a covered group. Sparse; cleared every tick. */
    private final Reference2IntOpenHashMap<Entity> assigned = new Reference2IntOpenHashMap<>();
    /** Steps this entity may take this tick, decided once per root. Sparse; cleared every tick. */
    private final Reference2IntOpenHashMap<Entity> entitled = new Reference2IntOpenHashMap<>();
    /** The last round in which an entitled entity stepped this tick; absent means none. Cleared every tick. */
    private final Reference2IntOpenHashMap<Entity> lastRound = new Reference2IntOpenHashMap<>();
    private final ArrayList<Entity> passengerScratch = new ArrayList<>();
    private final Consumer<Entity> roundOne = this::roundOne;
    private final Consumer<Entity> snapshotRoot = this::snapshotRoot;

    private FieldIndex index = FieldIndex.EMPTY;
    /** Vanilla's per-entity body of this tick's entity loop (captures this tick's profiler and tick-rate manager). */
    private Consumer<Entity> vanillaBody;

    private LevelStepper(ServerLevel level) {
        this.level = level;
        this.access = (StepLevel) level;
        this.assigned.defaultReturnValue(NONE);
        this.entitled.defaultReturnValue(NONE);
        this.entities = scheduler.addGroup("entities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Entity root) {
                return LevelStepper.this.stillEligible(root);
            }

            @Override
            public void step(Entity root) {
                LevelStepper.this.extraStep(root);
            }
        });
    }

    /** Registers the game-bus listeners. Called once from the mod constructor. */
    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, LevelStepper::onLeave);
    }

    /**
     * Starts {@code level}'s tick with {@code index}, the index {@link FieldManager} has just built for it. Must be
     * called from {@code FieldManager}'s {@code LevelTickEvent.Pre} callback, after the snapshot (D19).
     */
    public static void beginTick(ServerLevel level, FieldIndex index) {
        StepLevel access = (StepLevel) level;
        LevelStepper stepper = access.localtime$stepper();
        if (index.isEmpty()) {
            if (stepper != null) {
                access.localtime$setStepper(null); // drops every phase and all per-tick state of this level
            }
            return;
        }
        if (stepper == null) {
            stepper = new LevelStepper(level);
            access.localtime$setStepper(stepper);
        }
        stepper.begin(index);
    }

    /**
     * The phase (0 to 3) currently stored for {@code entity} in {@code level}: 0 when it has none or no field is active
     * there. For tests and diagnostics.
     */
    public static int phaseOf(ServerLevel level, Entity entity) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? 0 : stepper.phases.getInt(entity);
    }

    /** Whether {@code level} currently has a stepper (a non-empty index this tick). For tests and diagnostics. */
    public static boolean isActive(ServerLevel level) {
        return ((StepLevel) level).localtime$stepper() != null;
    }

    private void begin(FieldIndex index) {
        if (scheduler.isRunning()) {
            LocalTime.LOGGER.error("LocalTime: level tick began while extra rounds were running; ignored");
            return;
        }
        this.index = index;
        scheduler.clear();
        assigned.clear();
        entitled.clear();
        lastRound.clear();
        vanillaBody = null;
        try {
            access.localtime$forEachInTickList(snapshotRoot);
        } catch (UnsupportedOperationException e) {
            // The tick list is being iterated: this was called from inside an entity loop, which D19 rules out.
            // Without a plan every entity is ordinary this tick.
            assigned.clear();
            LocalTime.LOGGER.error("LocalTime: level tick began inside the entity loop; no field applies this tick", e);
        }
        dropStalePhases();
    }

    /** The snapshot of one tick-list entity: assigns its group's rate if it is a covered root without a player. */
    private void snapshotRoot(Entity entity) {
        if (entity.isPassenger() || entity.isRemoved() || entity instanceof Player || entity instanceof PartEntity<?>) {
            return;
        }
        if (entity.isVehicle() && hasPlayerPassenger(entity)) {
            return; // W1b: a group with a player is excluded; unit W3 replaces this
        }
        Field field = index.resolve(entity.getX(), entity.getY(), entity.getZ());
        if (field == null) {
            return; // ordinary: no entry
        }
        int rate = field.rateQuarters();
        assigned.put(entity, rate);
        if (entity.isVehicle()) {
            assignPassengers(entity, rate);
        }
    }

    private void assignPassengers(Entity vehicle, int rate) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            assigned.put(p, rate);
            if (p.isVehicle()) {
                assignPassengers(p, rate);
            }
        }
    }

    /**
     * Drops the phase of every entity that is not, at this snapshot, the root of an assigned group, except an entity
     * that is not in the tick list (nobody ticks it, so its clock stands still, as for a frozen entity).
     */
    private void dropStalePhases() {
        if (phases.isEmpty()) {
            return;
        }
        ObjectIterator<Reference2IntMap.Entry<Entity>> it = phases.reference2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            Entity e = it.next().getKey();
            boolean keep;
            if (e.isRemoved() || e.level() != level) {
                keep = false;
            } else if (!access.localtime$isInTickList(e)) {
                keep = true;
            } else {
                keep = !e.isPassenger() && assigned.containsKey(e);
            }
            if (!keep) {
                it.remove();
            }
        }
    }

    /**
     * Called by the mixin with the consumer vanilla is about to pass to {@code EntityTickList.forEach}; returns the
     * consumer to pass instead.
     */
    public Consumer<Entity> wrapEntityLoop(Consumer<Entity> vanilla) {
        if (scheduler.isRunning()) {
            return vanilla; // never re-enter the planner from inside a step
        }
        vanillaBody = vanilla;
        return roundOne;
    }

    /** Round one: commits the entity's root group if needed, then runs or skips vanilla's own body for the entity. */
    private void roundOne(Entity entity) {
        Consumer<Entity> vanilla = vanillaBody;
        if (scheduler.isRunning()
                || entity.isRemoved()
                || entity instanceof PartEntity<?>
                || level.tickRateManager().isEntityFrozen(entity)) {
            // Vanilla does nothing for a removed entity and only applies its discard rule to a frozen one; part
            // entities are never ticked by this loop. None of them commits a clock.
            vanilla.accept(entity);
            return;
        }
        int steps = entitled.getInt(entity);
        if (steps == NONE) {
            Entity root = entity.getRootVehicle();
            if (assigned.containsKey(root) && !entitled.containsKey(root)) {
                commit(root);
                steps = entitled.getInt(entity);
            }
            if (steps == NONE) {
                vanilla.accept(entity); // ordinary, excluded, joined this tick, or an ineligible root's group
                return;
            }
        }
        if (steps == 0) {
            skipStep(entity);
            return;
        }
        Entity vehicle = entity.getVehicle();
        if (vehicle != null && !vehicle.isRemoved() && vehicle.hasPassenger(entity)) {
            // A passenger: vanilla's body runs its despawn check and returns at the vehicle check. Its step comes
            // through its vehicle's tickPassenger, guarded by mayStepPassenger.
            vanilla.accept(entity);
            return;
        }
        if (lastRound.getInt(entity) >= ROUND_ONE) {
            // Already stepped in round one (as a passenger, before it was dismounted): never twice in a round.
            skipStep(entity);
            return;
        }
        lastRound.put(entity, ROUND_ONE);
        vanilla.accept(entity);
        if (steps >= 2 && !entity.isPassenger() && !entity.isRemoved()) {
            entities.add(entity, steps);
        }
    }

    /**
     * Round one for an entity that takes no step now: no despawn check and no tick. Vanilla's discard rule
     * ({@code ServerLevel.shouldDiscardEntity}: animals while spawn-animals is off, NPCs while spawn-NPCs is off) is
     * server policy rather than simulation, so it still applies. Peaceful-difficulty removal is not part of that rule:
     * it happens in {@code Mob.checkDespawn}, which is part of the entity's own simulation, so on a tick without a step
     * it is delayed until the entity's next step. That is accepted.
     */
    private void skipStep(Entity entity) {
        if (access.localtime$shouldDiscard(entity)) {
            entity.discard();
        }
    }

    /**
     * Decides, once per tick, the steps of {@code root}, whose group has an assignment, if it is eligible now; records
     * them as the entitlement of the root and of each current member with an assignment. An ineligible root is left
     * untouched (no phase change, no entitlement), so vanilla's own body applies vanilla's policy to it.
     */
    private void commit(Entity root) {
        if (!eligible(root)) {
            return;
        }
        int rate = assigned.getInt(root);
        int phase = phases.getInt(root);
        int steps = StepClock.steps(phase, rate);
        int next = StepClock.nextPhase(phase, rate);
        if (next == 0) {
            phases.removeInt(root);
        } else {
            phases.put(root, next);
        }
        entitled.put(root, steps);
        if (root.isVehicle()) {
            entitleMembers(root, steps);
        }
    }

    private void entitleMembers(Entity vehicle, int steps) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (assigned.containsKey(p)) {
                entitled.put(p, steps);
            }
            if (p.isVehicle()) {
                entitleMembers(p, steps);
            }
        }
    }

    /** Whether vanilla's loop would really tick the root group {@code root} now (requirement list of W1b, item 7). */
    private boolean eligible(Entity root) {
        return !root.isRemoved()
                && root.level() == level
                && !root.isPassenger()
                && !(root instanceof Player)
                && access.localtime$isInTickList(root)
                && !level.tickRateManager().isEntityFrozen(root)
                // The same chunk-ticket lookup vanilla's loop uses; it never loads a chunk.
                && level.getChunkSource().chunkMap.getDistanceManager()
                        .inEntityTickingRange(root.chunkPosition().toLong())
                // W1b: a group a player has joined is excluded.
                && !(root.isVehicle() && hasPlayerPassenger(root));
    }

    /** Whether a passenger at any depth below {@code vehicle} is a player. */
    private static boolean hasPlayerPassenger(Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p instanceof Player || (p.isVehicle() && hasPlayerPassenger(p))) {
                return true;
            }
        }
        return false;
    }

    /** The round of a dispatch happening now: the running extra round, otherwise round one. */
    private int currentRound() {
        int r = scheduler.currentRound();
        return r == RoundScheduler.NOT_RUNNING ? ROUND_ONE : r;
    }

    /**
     * Whether {@code passenger} may take a step now as a passenger of {@code vehicle}. Called by the mixin at the head
     * of {@code ServerLevel.tickPassenger}; false cancels that call, which also withholds the passenger's own riders.
     * When this returns true the step is recorded as taken in the current round.
     */
    public boolean mayStepPassenger(Entity vehicle, Entity passenger) {
        int round = currentRound();
        int steps = entitled.getInt(passenger);
        if (steps == NONE && round == ROUND_ONE) {
            return true; // ordinary entity in round one: vanilla
        }
        if (passenger.isRemoved() || passenger.getVehicle() != vehicle
                || !(passenger instanceof Player || access.localtime$isInTickList(passenger))) {
            return true; // vanilla does not tick it (it stops riding, or does nothing): leave that to vanilla
        }
        return claimStep(passenger, steps, round);
    }

    /** Applies the dispatch rule to an entity about to step in {@code round}; records the step if allowed. */
    private boolean claimStep(Entity entity, int steps, int round) {
        if (round == ROUND_ONE) {
            if (steps == NONE) {
                return true;
            }
            if (steps == 0 || lastRound.getInt(entity) >= ROUND_ONE) {
                return false;
            }
        } else if (steps < round || lastRound.getInt(entity) >= round) {
            return false; // includes every entity without an entitlement
        }
        lastRound.put(entity, round);
        return true;
    }

    /** Runs rounds 2 and up. Called by the mixin right after {@code tickBlockEntities()}. */
    public void runExtraRounds() {
        if (scheduler.isRunning()) {
            return; // re-entrant call from inside a step: refused, the running rounds continue
        }
        try {
            if (scheduler.pending() > 0) {
                ProfilerFiller profiler = level.getProfiler();
                profiler.push("localtimeExtraRounds");
                try {
                    scheduler.runExtraRounds();
                } finally {
                    profiler.pop();
                }
            }
        } finally {
            vanillaBody = null;
            assigned.clear();
            entitled.clear();
            lastRound.clear();
        }
    }

    /** The recheck before every extra step of a root group (requirement list of unit W1b, item 7). */
    private boolean stillEligible(Entity root) {
        int round = currentRound();
        return entitled.getInt(root) >= round
                && lastRound.getInt(root) < round
                && eligible(root);
    }

    /** One extra simulation step of a root group: vanilla's per-entity body for each passenger, then for the root. */
    private void extraStep(Entity root) {
        Consumer<Entity> vanilla = vanillaBody;
        int round = currentRound();
        if (root.isVehicle()) {
            ArrayList<Entity> passengers = passengerScratch;
            collectPassengers(root, passengers);
            try {
                for (int i = 0; i < passengers.size(); i++) {
                    Entity p = passengers.get(i);
                    Entity vehicle = p.getVehicle();
                    // Only a passenger entitled to this round that vanilla's loop would visit, and only while its
                    // vehicle is valid, so vanilla's body runs the despawn check and returns at the vehicle check
                    // instead of ticking it as a root.
                    if (entitled.getInt(p) >= round && lastRound.getInt(p) < round
                            && !p.isRemoved() && p.level() == level && access.localtime$isInTickList(p)
                            && vehicle != null && !vehicle.isRemoved() && vehicle.hasPassenger(p)) {
                        vanilla.accept(p);
                    }
                }
            } finally {
                passengers.clear();
            }
        }
        lastRound.put(root, round);
        vanilla.accept(root);
    }

    private static void collectPassengers(Entity vehicle, ArrayList<Entity> out) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            out.add(p);
            if (p.isVehicle()) {
                collectPassengers(p, out);
            }
        }
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelStepper stepper = ((StepLevel) level).localtime$stepper();
            if (stepper != null) {
                stepper.phases.removeInt(event.getEntity());
            }
        }
    }
}
