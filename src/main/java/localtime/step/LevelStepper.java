package localtime.step;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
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
 * level's stepper is dropped together with every stored phase, and the hooks in {@code ServerLevelMixin} see
 * {@code null} and leave vanilla untouched (one null check per level tick and per passenger tick, nothing else).
 *
 * <p><b>Invariants</b>, for every entity in every level tick:
 * <ol>
 * <li>(I1) It never takes more steps than the allowance fixed for it at the snapshot.</li>
 * <li>(I2) It never takes two steps in one round, in any role (root or rider).</li>
 * <li>(I3) An allowance belongs to the entity through its snapshot group and is never replaced by another group's.</li>
 * <li>(I4) A clock (a stored phase) advances only when its root is really about to be dispatched by vanilla.</li>
 * <li>(I5) An entity that is not disturbed during the tick takes exactly its allowance.</li>
 * </ol>
 * An entity without a plan behaves exactly as in vanilla in round one and never steps in rounds 2 and up. After a
 * mid-tick regrouping (mounting, dismounting, a player boarding) an entity may take fewer steps than its allowance (a
 * rider takes at most as many steps as its current vehicle is dispatched), never more.
 *
 * <p><b>A. Plan at the snapshot</b> ({@link #beginTick}). The level's entity tick list is walked once. For every root
 * (no vehicle) that a field covers at its feet ({@link FieldIndex#resolve}) and whose group contains no player (players
 * are excluded in unit W1b; unit W3 replaces this) one <em>plan</em> is made: its root, and a <em>preview</em> computed
 * with {@link StepClock} from the root's stored phase and the field's rate (the steps of this tick and the phase that
 * follows). The preview does not change the stored phase. The root and every passenger at any depth record a reference
 * to that plan (page 2: "A target keeps its assigned rate for that tick"). Nothing is recorded for any other entity, so
 * the per-tick state is sparse; an entity that joins the level after the snapshot has no plan and is ordinary for that
 * tick (page 3, item 2). Plan and member records are pooled and reused, so a steady-state tick allocates nothing for
 * them. A plan is unresolved, committed or void.
 *
 * <p><b>B. Allowance.</b> An entity's allowance is its own plan's preview steps while that plan is unresolved or
 * committed. If its plan is void the entity is ordinary for the rest of the tick: at most one step, in round one, and
 * only if it has not already stepped in round one. Without a plan it is ordinary exactly as in vanilla. No allowance is
 * ever copied from one group onto a member of another.
 *
 * <p><b>C. Resolving a plan</b> (the clock commit), exactly once, at the first moment vanilla is really about to
 * dispatch the plan's own root: at the root's round-one visit while it is a root (committed if it is eligible now: in
 * the tick list, in this level, not frozen by the tick-rate manager, inside entity-ticking range by the ticket lookup
 * vanilla's loop uses, which never loads a chunk, and carrying no player; otherwise void, the phase untouched, and
 * vanilla's own body runs for it), or at the head of {@code ServerLevel.tickPassenger} when the root is ticked as
 * someone's passenger (it was mounted after the snapshot): committed if vanilla will tick it there and its current group
 * contains no player, void if the group contains a player. Committing stores the previewed next phase. A member that is
 * not its plan's root never resolves the plan; dispatched while the plan is unresolved, it uses the preview. A plan
 * whose root is never dispatched stays unresolved and its root's phase stays as it was. One addition: a root whose plan
 * is still unresolved when its own slot steps it as an eligible root in round 2 or later (only possible if it was riding
 * at its round-one visit and its vehicle never dispatched it) commits there, just before that step.
 *
 * <p><b>D. Round one.</b> {@code ServerLevelMixin} replaces the consumer that {@code ServerLevel.tick} passes to
 * {@code EntityTickList.forEach} with {@link #roundOne}, which, for each entity vanilla visits, either calls vanilla's
 * own per-entity body (the discard rule, the frozen check, {@code checkDespawn}, the ticking-range and vehicle checks
 * and {@code guardEntityTick(this::tickNonPassenger, entity)}, with vanilla's profiler scopes) at the entity's vanilla
 * position, or skips it ({@link #skipStep}: only the discard rule). A removed, part or frozen entity, and an entity
 * without a plan, gets vanilla's body and nothing is written. A rider with allowance 0 is skipped; any other rider gets
 * vanilla's body (its despawn check; vanilla returns at the vehicle check), and its step comes through its vehicle's
 * {@code tickPassenger}. A root resolves its plan if it is that plan's unresolved root; then, if its plan is void, it
 * takes one ordinary step unless it already stepped in round one; otherwise it takes a step if its allowance is at least
 * 1 and it has not stepped in round one. (A root that now carries a player but is not its plan's root, a member that
 * dismounted and was boarded by a player, is therefore held to its allowance too: one step at most, none with
 * allowance 0, so I1 holds; its later rounds are declined while it carries the player, see E.) Every entity whose plan is not void and whose allowance is 2 or more gets one
 * slot in the scheduler's entity group at its round-one visit, in vanilla's visiting order, root or rider.
 *
 * <p><b>E. Rounds 2 and up</b> run from {@link #runExtraRounds()}, which the mixin calls right after
 * {@code tickBlockEntities()}: after both vanilla phases that step things, still inside the branch of
 * {@code ServerLevel.tick} that ticks entities. Each slot is decided afresh in every round. The scheduler's recheck
 * drops it for the rest of the tick only for permanent reasons: the entity is removed or in another level, its
 * allowance is below the round, or its plan is void. Otherwise, in round {@code r}: a rider of a valid vehicle gets
 * vanilla's body if it is in the tick list (its despawn check, as vanilla's loop does for a passenger) and its step, if
 * any, comes from its vehicle; a root that already stepped in round {@code r} (as a rider earlier in the round) does
 * nothing; a root that is eligible now steps (vanilla's body); a root that is not eligible now (frozen, out of range,
 * not in the tick list, carrying a player) does nothing this round. In all three cases it keeps its slot.
 *
 * <p><b>F. Passenger dispatch</b> ({@link #mayStepPassenger}, called from the head of {@code tickPassenger}; a refusal
 * cancels that call and so also withholds the passenger's own riders). Vanilla's own early exits (removed, not riding
 * this vehicle, not in the tick list) are left to vanilla. A passenger without a plan may step in round one only. A
 * passenger with a plan first resolves it if it is that plan's unresolved root; it then may step only if its allowance
 * (B) is at least the current round and it has not stepped in this round. Round {@code r} is 1 during vanilla's entity
 * loop and {@code r} during extra round {@code r} ({@link RoundScheduler#currentRound()}). A vehicle that picks up a
 * passenger during its own tick therefore cannot give it a second step in the round, a step beyond its own allowance,
 * or a step in a round it was never given.
 *
 * <p><b>G. Phases at the snapshot.</b> A phase belongs to the clock of a root group. A stored phase is kept only if, at
 * this snapshot, the entity is a root, has no player in its group, is not removed, is in this level and a field covers
 * its feet: the same rule for entities in the tick list (where it is exactly "has a plan as its root") and outside it
 * (a parked root that is still covered keeps its phase without accruing; one that is outside every field loses it).
 * Phases are kept in memory only (never saved), carried across ticks and rate changes, and also released when the
 * entity leaves the level ({@link EntityLeaveLevelEvent}: removal, unload, dimension change) or when the level's index
 * becomes empty.
 *
 * <p>Server thread only.
 */
public final class LevelStepper {
    /** The round of vanilla's entity loop, and of any dispatch outside the extra rounds. */
    private static final int ROUND_ONE = 1;

    private static final byte UNRESOLVED = 0;
    private static final byte COMMITTED = 1;
    private static final byte VOID = 2;

    /** The plan of one snapshot group for one tick. Pooled. */
    private static final class Plan {
        Entity root;
        /** Previewed steps of this tick. */
        int steps;
        /** Previewed phase after this tick, stored when the plan is committed. */
        int nextPhase;
        byte state;
    }

    /** Per-tick record of an entity that has a plan (the snapshot root or one of its passengers). Pooled. */
    private static final class Member {
        Plan plan;
        /** The last round in which this entity stepped this tick; 0 if none. */
        int lastRound;
        /** Whether it has its slot in the scheduler's entity group this tick. */
        boolean queued;
    }

    private final ServerLevel level;
    private final StepLevel access;
    private final RoundScheduler scheduler = new RoundScheduler();
    private final RoundScheduler.Group<Entity> entities;

    /** Phase (1 to 3) of each root entity inside a field; absent means 0. Never saved. */
    private final Reference2IntOpenHashMap<Entity> phases = new Reference2IntOpenHashMap<>();
    /** This tick's member record of each entity with a plan. Sparse; cleared every tick. */
    private final Reference2ObjectOpenHashMap<Entity, Member> members = new Reference2ObjectOpenHashMap<>();
    private final ArrayList<Plan> planPool = new ArrayList<>();
    private int planCount;
    private final ArrayList<Member> memberPool = new ArrayList<>();
    private int memberCount;
    private final Consumer<Entity> roundOne = this::roundOne;
    private final Consumer<Entity> snapshotRoot = this::snapshotRoot;

    private FieldIndex index = FieldIndex.EMPTY;
    /** Vanilla's per-entity body of this tick's entity loop (captures this tick's profiler and tick-rate manager). */
    private Consumer<Entity> vanillaBody;

    private LevelStepper(ServerLevel level) {
        this.level = level;
        this.access = (StepLevel) level;
        this.entities = scheduler.addGroup("entities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Entity target) {
                return LevelStepper.this.stillEligible(target);
            }

            @Override
            public void step(Entity target) {
                LevelStepper.this.extraStep(target);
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
        resetTick();
        vanillaBody = null;
        try {
            access.localtime$forEachInTickList(snapshotRoot);
        } catch (UnsupportedOperationException e) {
            // The tick list is being iterated: this was called from inside an entity loop, which D19 rules out.
            // Without a plan every entity is ordinary this tick.
            resetTick();
            LocalTime.LOGGER.error("LocalTime: level tick began inside the entity loop; no field applies this tick", e);
        }
        dropStalePhases();
    }

    /** Forgets this tick's plans and members; pooled records drop their entity references. */
    private void resetTick() {
        if (memberCount == 0 && planCount == 0) {
            return;
        }
        members.clear();
        for (int i = 0; i < planCount; i++) {
            planPool.get(i).root = null;
        }
        planCount = 0;
        for (int i = 0; i < memberCount; i++) {
            memberPool.get(i).plan = null;
        }
        memberCount = 0;
    }

    /** The snapshot of one tick-list entity: makes a plan for its group if it is a covered root without a player. */
    private void snapshotRoot(Entity entity) {
        if (entity.isPassenger() || entity.isRemoved() || entity instanceof Player || entity instanceof PartEntity<?>) {
            return;
        }
        if (entity.isVehicle() && hasPlayerPassenger(entity)) {
            return; // W1b: a group with a player is excluded; unit W3 replaces this
        }
        Field field = index.resolve(entity.getX(), entity.getY(), entity.getZ());
        if (field == null) {
            return; // ordinary: no plan
        }
        int rate = field.rateQuarters();
        int phase = phases.getInt(entity);
        Plan plan = planCount < planPool.size() ? planPool.get(planCount) : addPlan();
        planCount++;
        plan.root = entity;
        plan.steps = StepClock.steps(phase, rate);
        plan.nextPhase = StepClock.nextPhase(phase, rate);
        plan.state = UNRESOLVED;
        addMember(entity, plan);
        if (entity.isVehicle()) {
            addPassengers(entity, plan);
        }
    }

    private Plan addPlan() {
        Plan p = new Plan();
        planPool.add(p);
        return p;
    }

    private void addMember(Entity entity, Plan plan) {
        Member m;
        if (memberCount < memberPool.size()) {
            m = memberPool.get(memberCount);
        } else {
            m = new Member();
            memberPool.add(m);
        }
        memberCount++;
        m.plan = plan;
        m.lastRound = 0;
        m.queued = false;
        members.put(entity, m);
    }

    private void addPassengers(Entity vehicle, Plan plan) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            addMember(p, plan);
            if (p.isVehicle()) {
                addPassengers(p, plan);
            }
        }
    }

    /**
     * Rule G: keeps a stored phase only if, at this snapshot, the entity is a root without a player in its group, not
     * removed, in this level and covered by a field at its feet. For an entity in the tick list that is exactly "the
     * snapshot made a plan with it as root"; for one outside the tick list it is checked here ({@link FieldIndex#resolve}
     * loads nothing).
     */
    private void dropStalePhases() {
        if (phases.isEmpty()) {
            return;
        }
        ObjectIterator<Reference2IntMap.Entry<Entity>> it = phases.reference2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            Entity e = it.next().getKey();
            boolean keep;
            Member m = members.get(e);
            if (m != null) {
                keep = m.plan.root == e;
            } else if (e.isRemoved() || e.level() != level || access.localtime$isInTickList(e)) {
                keep = false; // a tick-list entity without its own plan is a passenger, uncovered or with a player
            } else {
                keep = !e.isPassenger()
                        && !(e.isVehicle() && hasPlayerPassenger(e))
                        && index.resolve(e.getX(), e.getY(), e.getZ()) != null;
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

    /** Round one (rule D): runs or skips vanilla's own body for one entity vanilla visits. */
    private void roundOne(Entity entity) {
        Consumer<Entity> vanilla = vanillaBody;
        if (scheduler.isRunning()
                || entity.isRemoved()
                || entity instanceof PartEntity<?>
                || level.tickRateManager().isEntityFrozen(entity)) {
            // Vanilla does nothing for a removed entity and only applies its discard rule to a frozen one; part
            // entities are never ticked by this loop. None of them resolves a plan.
            vanilla.accept(entity);
            return;
        }
        Member m = members.get(entity);
        if (m == null) {
            vanilla.accept(entity); // no plan: vanilla, nothing written
            return;
        }
        Plan plan = m.plan;
        if (isRiding(entity)) {
            // A rider: vanilla's body runs its despawn check and returns at the vehicle check. Its step comes through
            // its vehicle's tickPassenger, guarded by mayStepPassenger. Its own plan is not resolved here.
            if (plan.state != VOID) {
                queue(entity, m);
                if (plan.steps == 0) {
                    skipStep(entity);
                    return;
                }
            }
            vanilla.accept(entity);
            return;
        }
        if (plan.root == entity && plan.state == UNRESOLVED) {
            if (eligible(entity)) {
                commit(plan);
            } else {
                plan.state = VOID; // phase untouched; vanilla's own body applies vanilla's policy below
            }
        }
        if (plan.state != VOID) {
            queue(entity, m);
            if (plan.steps == 0) {
                skipStep(entity);
                return;
            }
        }
        if (m.lastRound >= ROUND_ONE) {
            // Already stepped in round one (as a rider, before it was dismounted): never twice in a round.
            skipStep(entity);
            return;
        }
        m.lastRound = ROUND_ONE;
        vanilla.accept(entity);
    }

    /** Gives {@code entity} its slot for rounds 2 and up, once per tick, if its allowance is 2 or more. */
    private void queue(Entity entity, Member m) {
        if (!m.queued && m.plan.steps >= 2) {
            m.queued = true;
            entities.add(entity, m.plan.steps);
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

    /** Commits {@code plan}: stores the previewed next phase of its root. */
    private void commit(Plan plan) {
        plan.state = COMMITTED;
        if (plan.nextPhase == 0) {
            phases.removeInt(plan.root);
        } else {
            phases.put(plan.root, plan.nextPhase);
        }
    }

    /** Whether {@code entity} rides a vehicle that vanilla's loop treats as valid (its body returns for it). */
    private static boolean isRiding(Entity entity) {
        Entity vehicle = entity.getVehicle();
        return vehicle != null && !vehicle.isRemoved() && vehicle.hasPassenger(entity);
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
     * Whether {@code passenger} may take a step now as a passenger of {@code vehicle} (rule F). Called by the mixin at
     * the head of {@code ServerLevel.tickPassenger}; false cancels that call, which also withholds the passenger's own
     * riders. When this returns true for an entity with a plan, the step is recorded as taken in the current round.
     */
    public boolean mayStepPassenger(Entity vehicle, Entity passenger) {
        if (passenger.isRemoved() || passenger.getVehicle() != vehicle
                || !(passenger instanceof Player || access.localtime$isInTickList(passenger))) {
            return true; // vanilla does not tick it (it stops riding, or does nothing): leave that to vanilla
        }
        int round = currentRound();
        Member m = members.get(passenger);
        if (m == null) {
            return round == ROUND_ONE; // no plan: vanilla in round one, never in rounds 2 and up
        }
        Plan plan = m.plan;
        if (plan.root == passenger && plan.state == UNRESOLVED) {
            // The plan's own root, mounted after the snapshot, is about to be dispatched as a passenger.
            Entity root = passenger.getRootVehicle();
            if (root instanceof Player || (root.isVehicle() && hasPlayerPassenger(root))) {
                plan.state = VOID;
            } else {
                commit(plan);
            }
        }
        if (plan.state == VOID) {
            if (round != ROUND_ONE || m.lastRound >= ROUND_ONE) {
                return false;
            }
        } else if (plan.steps < round || m.lastRound >= round) {
            return false;
        }
        m.lastRound = round;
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
            resetTick();
        }
    }

    /**
     * The recheck before every extra round of a slot (rule E): false drops the slot for the rest of the tick, so only
     * permanent reasons answer false. Whether the entity can step in this round is decided by {@link #extraStep}.
     */
    private boolean stillEligible(Entity entity) {
        Member m = members.get(entity);
        return m != null
                && m.plan.state != VOID
                && m.plan.steps >= currentRound()
                && !entity.isRemoved()
                && entity.level() == level;
    }

    /** One entity's slot in an extra round (rule E). May decline; the slot is kept either way. */
    private void extraStep(Entity entity) {
        Member m = members.get(entity);
        if (m == null) {
            return;
        }
        Consumer<Entity> vanilla = vanillaBody;
        int round = currentRound();
        if (isRiding(entity)) {
            // As vanilla's loop does for a passenger: its despawn check; vanilla's body returns at the vehicle check.
            // Its step, if any, comes from its vehicle through tickPassenger.
            if (access.localtime$isInTickList(entity)) {
                vanilla.accept(entity);
            }
            return;
        }
        if (m.lastRound >= round) {
            return; // already stepped in this round, as a rider
        }
        if (!eligible(entity)) {
            return; // not now; it may be again in a later round
        }
        Plan plan = m.plan;
        if (plan.root == entity && plan.state == UNRESOLVED) {
            commit(plan);
        }
        m.lastRound = round;
        vanilla.accept(entity);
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
