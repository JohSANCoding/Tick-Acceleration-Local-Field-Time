package localtime.step;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.ArrayList;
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
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The Minecraft-side bridge that steps non-player entities of one {@link ServerLevel} on their local clocks
 * (Local-Time.md, page 3). The round logic itself is in the pure {@link RoundScheduler}.
 *
 * <p><b>Lifetime.</b> A level has a stepper only while its field index is non-empty. {@link #beginTick} is called once
 * per level tick from {@link FieldManager}'s own {@code LevelTickEvent.Pre} callback, right after that tick's index is
 * built (DECISIONS.md, D19). When the index is empty the level's stepper is dropped together with every cached phase,
 * and the hooks in {@code ServerLevelMixin} see {@code null} and leave vanilla untouched (one null check per level
 * tick, nothing per entity).
 *
 * <p><b>Round one is vanilla's tick.</b> {@code ServerLevelMixin} replaces the consumer that
 * {@code ServerLevel.tick} passes to {@code EntityTickList.forEach} with {@link #roundOne}. For each entity vanilla
 * visits, it decides the entity's fate for this tick first and then either calls vanilla's own per-entity body (the
 * discard rule, the frozen check, {@code checkDespawn}, the ticking-range and vehicle checks and
 * {@code guardEntityTick(this::tickNonPassenger, entity)}, with vanilla's profiler scopes) at the entity's vanilla
 * position, or, for a tick in which it earned no step, skips it. Roots that earned two or more steps are added to the
 * scheduler's entity group in that same order.
 *
 * <p><b>Extra rounds</b> run from {@link #runExtraRounds()}, which the mixin calls right after
 * {@code tickBlockEntities()}: after both vanilla phases that step things, still inside the branch of
 * {@code ServerLevel.tick} that ticks entities. Each extra step of a root group calls the same vanilla per-entity body
 * again, first for each of the group's passengers (their despawn checks; vanilla's body returns for a passenger whose
 * vehicle is valid) and then for the root (its despawn check and its tick, which ticks the passengers through
 * {@code tickPassenger}, as vanilla does).
 *
 * <p><b>Rate assignment.</b> Once per root group per tick, at the feet of the root vehicle, by
 * {@link FieldIndex#resolve}. The result holds for the whole tick. {@code null} is a final exit: the root's phase is
 * discarded and it takes one ordinary step. The phase is per root entity, kept in memory only (never saved), carried
 * across ticks and rate changes while it stays in any field, and released when the entity leaves the level
 * ({@link EntityLeaveLevelEvent}: removal, unload, dimension change) or when the level's index becomes empty.
 *
 * <p><b>Players are excluded in unit W1b</b> (decided in {@link #decide}): a root group with a player anywhere in it
 * (root or passenger at any depth) takes exactly one ordinary vanilla step and its clock is neither advanced nor
 * cleared. Unit W3 replaces this.
 *
 * <p>Server thread only.
 */
public final class LevelStepper {
    private static final int UNDECIDED = -1;

    private final ServerLevel level;
    private final StepLevel access;
    private final RoundScheduler scheduler = new RoundScheduler();
    private final RoundScheduler.Group<Entity> entities;
    /** Unit W4a: the block-entity phase group, added to the scheduler after the entity group. */
    private final BlockEntityStepper blockEntities;

    /** Phase (1 to 3) of each root entity inside a field; absent means 0. Never saved. */
    private final Reference2IntOpenHashMap<Entity> phases = new Reference2IntOpenHashMap<>();
    /** Steps decided this tick, per root vehicle. Cleared every tick. */
    private final Reference2IntOpenHashMap<Entity> decided = new Reference2IntOpenHashMap<>();
    /** Entities that joined this level since this tick's snapshot. Cleared every tick. */
    private final ReferenceOpenHashSet<Entity> joined = new ReferenceOpenHashSet<>();
    private final ArrayList<Entity> passengerScratch = new ArrayList<>();
    private final Consumer<Entity> roundOne = this::roundOne;

    private FieldIndex index = FieldIndex.EMPTY;
    /** Vanilla's per-entity body of this tick's entity loop (captures this tick's profiler and tick-rate manager). */
    private Consumer<Entity> vanillaBody;

    private LevelStepper(ServerLevel level) {
        this.level = level;
        this.access = (StepLevel) level;
        this.decided.defaultReturnValue(UNDECIDED);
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
        this.blockEntities = new BlockEntityStepper(level, scheduler);
    }

    /** Unit W4a: this level's block-entity stepper (the scheduler's second phase group). */
    BlockEntityStepper blockEntities() {
        return blockEntities;
    }

    /** Registers the game-bus listeners. Called once from the mod constructor. */
    public static void registerEvents() {
        // Lowest priority and not receiving cancelled events: a join another listener cancels never happens.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, EntityJoinLevelEvent.class, LevelStepper::onJoin);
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
        decided.clear();
        joined.clear();
        vanillaBody = null;
        blockEntities.begin(index);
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

    /** Round one: decides the entity's fate for this tick, then runs or skips vanilla's own body for it. */
    private void roundOne(Entity entity) {
        Consumer<Entity> vanilla = vanillaBody;
        if (scheduler.isRunning()
                || entity.isRemoved()
                || entity instanceof PartEntity<?>
                || level.tickRateManager().isEntityFrozen(entity)) {
            // Vanilla does nothing for a removed entity and only applies its discard rule to a frozen one; part
            // entities are never ticked by this loop. None of them is planned or touches a clock.
            vanilla.accept(entity);
            return;
        }
        Entity root = entity.getRootVehicle();
        int steps = stepsFor(root);
        if (steps == 0) {
            // Slow field, no step earned this tick: no despawn check and no tick. Vanilla's discard rule is server
            // policy rather than simulation, so it still applies.
            if (access.localtime$shouldDiscard(entity)) {
                entity.discard();
            }
            return;
        }
        vanilla.accept(entity);
        if (steps >= 2 && root == entity && !entity.isPassenger() && !entity.isRemoved()) {
            entities.add(entity, steps);
        }
    }

    /** The steps this root group earns this tick: decided once per root per tick, then reused. */
    private int stepsFor(Entity root) {
        int steps = decided.getInt(root);
        if (steps == UNDECIDED) {
            steps = decide(root);
            decided.put(root, steps);
        }
        return steps;
    }

    private int decide(Entity root) {
        // W1b: players are excluded. A group containing a player (root or passenger at any depth) takes exactly one
        // ordinary vanilla step and has no clock; unit W3 handles players. A group containing an entity that joined
        // this level during this tick also takes one ordinary step and waits for the next tick (page 3, item 2).
        if (root instanceof Player || joined.contains(root) || (root.isVehicle() && hasExcludedPassenger(root))) {
            return 1;
        }
        Field field = index.resolve(root.getX(), root.getY(), root.getZ());
        if (field == null) {
            phases.removeInt(root); // final exit: discard the phase; never feed normal speed into the clock
            return 1;
        }
        int phase = phases.getInt(root);
        int rate = field.rateQuarters();
        int steps = StepClock.steps(phase, rate);
        int next = StepClock.nextPhase(phase, rate);
        if (next == 0) {
            phases.removeInt(root);
        } else {
            phases.put(root, next);
        }
        return steps;
    }

    /** Whether a passenger at any depth below {@code vehicle} is a player or joined this level during this tick. */
    private boolean hasExcludedPassenger(Entity vehicle) {
        for (Entity passenger : vehicle.getPassengers()) {
            if (passenger instanceof Player || joined.contains(passenger)
                    || (passenger.isVehicle() && hasExcludedPassenger(passenger))) {
                return true;
            }
        }
        return false;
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
            decided.clear();
        }
    }

    /** The recheck before every extra step of a root group (requirement list of unit W1b, item 7). */
    private boolean stillEligible(Entity root) {
        return !root.isRemoved()
                && root.level() == level
                && !root.isPassenger()
                && access.localtime$isInTickList(root)
                && !level.tickRateManager().isEntityFrozen(root)
                // The same chunk-ticket lookup vanilla's loop uses; it never loads a chunk.
                && level.getChunkSource().chunkMap.getDistanceManager()
                        .inEntityTickingRange(root.chunkPosition().toLong())
                // A player or a newly joined entity that mounted during this tick must not ride along.
                && !(root.isVehicle() && hasExcludedPassenger(root));
    }

    /** One extra simulation step of a root group: vanilla's per-entity body for each passenger, then for the root. */
    private void extraStep(Entity root) {
        Consumer<Entity> vanilla = vanillaBody;
        if (root.isVehicle()) {
            ArrayList<Entity> passengers = passengerScratch;
            collectPassengers(root, passengers);
            try {
                for (int i = 0; i < passengers.size(); i++) {
                    Entity p = passengers.get(i);
                    Entity vehicle = p.getVehicle();
                    // Only a passenger vanilla's loop would visit, and only while its vehicle is valid, so vanilla's
                    // body runs the despawn check and returns at the vehicle check instead of ticking it as a root.
                    if (!p.isRemoved() && p.level() == level && access.localtime$isInTickList(p)
                            && vehicle != null && !vehicle.isRemoved() && vehicle.hasPassenger(p)) {
                        vanilla.accept(p);
                    }
                }
            } finally {
                passengers.clear();
            }
        }
        vanilla.accept(root);
    }

    private static void collectPassengers(Entity vehicle, ArrayList<Entity> out) {
        for (Entity passenger : vehicle.getPassengers()) {
            out.add(passenger);
            if (passenger.isVehicle()) {
                collectPassengers(passenger, out);
            }
        }
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelStepper stepper = ((StepLevel) level).localtime$stepper();
            if (stepper != null) {
                stepper.joined.add(event.getEntity());
            }
        }
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelStepper stepper = ((StepLevel) level).localtime$stepper();
            if (stepper != null) {
                stepper.phases.removeInt(event.getEntity());
                stepper.joined.remove(event.getEntity());
            }
        }
    }
}
