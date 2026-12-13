package localtime.step;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import localtime.LocalTime;
import localtime.clock.StepClock;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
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
 * {@code null} and leave vanilla untouched (one null check per level tick, per root dispatch and per passenger
 * dispatch, nothing else).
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
 * (no vehicle) that a field covers at its feet ({@link FieldIndex#resolve}) and whose group contains no player (for a
 * group with exactly one player see G) one <em>plan</em> is made: its root, and a <em>preview</em> computed
 * with {@link StepClock} from the root's stored phase and the field's rate (the steps of this tick and the phase that
 * follows). The preview does not change the stored phase. The root and every passenger at any depth record a reference
 * to that plan (page 2: "A target keeps its assigned rate for that tick"). Nothing is recorded for any other entity, so
 * the per-tick state is sparse; an entity that joins the level after the snapshot has no plan and is ordinary for that
 * tick (page 3, item 2). Plan and member records are pooled and reused, so a steady-state tick allocates nothing for
 * them. A plan is unresolved or committed; nothing else. While the game is not running normally at the snapshot
 * ({@code TickRateManager.runsNormally()} is false: {@code /tick freeze}, between {@code /tick step} ticks) no plan is
 * made at all and the walk is skipped: every entity is then exactly vanilla for that tick (frozen entities do not tick;
 * players and groups carrying a player tick once), so nothing can commit a clock or take a slot.
 *
 * <p><b>B. Allowance and the player exception.</b> An entity's allowance is its own plan's preview steps, wherever it
 * now is, for the whole tick. No allowance is ever copied from one group onto a member of another. A group
 * <em>carries a player</em> if its current root vehicle is a player or has a player passenger at any depth. A planned
 * entity whose current group carries a player never steps in rounds 2 and up and never commits a clock, whether or
 * not it is still in its snapshot group. In round one it is <em>ordinary now</em> (at most one step) if its current
 * root vehicle is its own plan's root: the snapshot group a player has boarded is ordinary as a whole. A member that
 * has left its group and is now in a group carrying a player keeps its snapshot cap in round one: at most one step,
 * and none if its allowance is 0 (W1b accepts that such an entity takes fewer steps, including 0).
 *
 * <p><b>C. The dispatch rule.</b> Steps are allowed, refused and recorded only where vanilla really dispatches one: at
 * the head of {@code ServerLevel.tickNonPassenger} ({@link #mayTickNonPassenger}, the root dispatch, whose only vanilla
 * caller is the entity loop's per-entity body, after its despawn check and its vehicle check) and at the head of
 * {@code ServerLevel.tickPassenger} ({@link #mayStepPassenger}, the rider dispatch; vanilla's own early exits there are
 * left to vanilla). Nothing marks a step before calling vanilla's body, so callbacks inside that body (the despawn
 * event, tick events) that change who rides whom are seen as they are at the real dispatch. A refusal cancels the call,
 * which also withholds the entity's own riders. For entity {@code e} in round {@code r} (1 during vanilla's loop and
 * whenever the extra rounds are not running, {@code r} during extra round {@code r},
 * {@link RoundScheduler#currentRound()}), checked in this order against the live situation:
 * <ol>
 * <li>no plan: allowed in round one, refused in rounds 2 and up;</li>
 * <li>the game is not running normally now (it was frozen after the snapshot): ordinary, that is allowed only in round
 * one and only if it has not stepped in round one; no clock is committed;</li>
 * <li>its current group carries a player (B): no clock is committed; refused in rounds 2 and up; in round one, if its
 * current root vehicle is its own plan's root it is ordinary (allowed if it has not stepped in round one), otherwise
 * it is allowed only if its allowance is at least 1 and it has not stepped in round one;</li>
 * <li>otherwise, if {@code e} is its plan's root and the plan is unresolved, the plan is committed now (I4: this is the
 * moment vanilla really dispatches it; the stored phase becomes the previewed next phase); then {@code e} is allowed
 * only if its allowance is at least {@code r} and it has not stepped in round {@code r}.</li>
 * </ol>
 * The rule applies to every caller of {@code tickNonPassenger} or {@code tickPassenger} while this tick's plans exist:
 * from {@link #beginTick} until the end of {@link #runExtraRounds()} (or until the next {@link #beginTick} if the level
 * did not tick entities). Afterwards no entity has a plan and every call is vanilla's.
 * An allowed step is recorded as taken in round {@code r}, counted ({@link #plannedRoundOneDispatches},
 * {@link #extraDispatches}) and reported to the {@linkplain #setDispatchObserver test observer}, if any. A plan whose
 * root is never really dispatched (frozen, outside entity-ticking range, not in the tick list, removed) stays
 * unresolved: its phase stays as it was and every member keeps its allowance.
 *
 * <p><b>D. Round one.</b> {@code ServerLevelMixin} replaces the consumer that {@code ServerLevel.tick} passes to
 * {@code EntityTickList.forEach} with {@link #roundOne}, which, for each entity vanilla visits, either calls vanilla's
 * own per-entity body (the discard rule, the frozen check, {@code checkDespawn}, the ticking-range and vehicle checks
 * and {@code guardEntityTick(this::tickNonPassenger, entity)}, with vanilla's profiler scopes) at the entity's vanilla
 * position, or skips it ({@link #skipStep}: only the discard rule). It records no step itself.
 * <ul>
 * <li>A removed or part entity, an entity without a plan, any entity while the game is not running normally (frozen
 * after the snapshot) and an ordinary-now entity get vanilla's body (the dispatch rule limits it); nothing is committed
 * or queued for them here.</li>
 * <li>Allowance 0: a rider of a valid vehicle, or a root that is not its plan's root, is skipped. Its plan's root that
 * is eligible now ({@link #eligible}: in the tick list, in this level, not frozen, inside entity-ticking range by the
 * ticket lookup vanilla's loop uses, which never loads a chunk, and carrying no player) commits the plan if it is
 * unresolved and is skipped: its zero is consumed without running any callback. Its plan's root that is not eligible
 * now gets vanilla's body and commits nothing (vanilla then does what it does for a frozen or out-of-range entity; if
 * vanilla does dispatch it after all, the dispatch rule commits and refuses).</li>
 * <li>Allowance 1 or more: a root that already stepped in round one (as a rider, earlier) is skipped, so its despawn
 * check does not run twice; anything else gets vanilla's body.</li>
 * </ul>
 * Every entity in the last two cases whose allowance is 2 or more gets one slot in the scheduler's entity group at its
 * round-one visit, in vanilla's visiting order, root or rider.
 *
 * <p><b>E. Rounds 2 and up</b> run from {@link #runExtraRounds()}, which the mixin calls right after
 * {@code tickBlockEntities()}: after both vanilla phases that step things, still inside the branch of
 * {@code ServerLevel.tick} that ticks entities. The scheduler's recheck drops a slot for the rest of the tick only for
 * permanent reasons: the entity is removed or in another level, or its allowance is below the round. Otherwise, in
 * round {@code r}, the slot records nothing and either does nothing or calls vanilla's body: while the game is not
 * running normally, or while the entity's current group carries a player, it does nothing; a rider of a valid vehicle gets vanilla's body if it is in the tick list (its despawn check, as vanilla's
 * loop does for a passenger; if a callback makes it a root, vanilla's root dispatch reaches the dispatch rule); a root
 * that already stepped in round {@code r} does nothing; a root that is eligible now gets vanilla's body (if a callback
 * mounts it first, vanilla returns at the vehicle check and its new vehicle can still dispatch it); a root that is not
 * eligible now does nothing. In every case it keeps its slot. Because slots can decline, the scheduler's count of slots
 * run is not a count of simulation steps; {@link #extraDispatches} is.
 * Unit W3d: a covered player with N >= 2 steps also gets a slot in the entity group, at its level path during round
 * one ({@link #addPlayer}), so at its place in vanilla's visiting order. In round r that slot runs the player's
 * level-path item {@code L_r} (counter, mining clock, immunity timers) if its decision is due for it
 * ({@code PlayerStepper.itemDue}); it is not a dispatch, records nothing here and has no plan.
 *
 * <p><b>G. Player groups (unit W3c).</b> A root whose group contains exactly one player, who carries nothing and is
 * eligible ({@code PlayerStepper}), and that a field covers at the root's feet, gets a plan <em>led by that player</em>
 * at the snapshot instead of no plan (rule R1; any other group with a player still gets none). Such a plan has no clock
 * of its own: its steps are the player's decision, committed when the plan is resolved, at the first round-one visit
 * of any member, before the root's vanilla tick, or at the first round-one dispatch if that comes first (rule R2). If
 * the player no longer rides the root then, the group is ordinary for the tick (one step). On a 0-step tick every
 * member is skipped (rule R3). In rounds 2 and up the root's slot dispatches the group as for any plan, except that
 * vanilla's {@code tickPassenger(vehicle, player)} is cancelled and the player's {@code L_r} and
 * {@code vehicle.positionRider(player)} run in its place (rule R5); the player has no entity slot of its own. A step
 * in rounds 2 and up needs the group intact ({@link #groupIntact}, rule R7): the root not removed, not dead or dying,
 * in this level, and the player riding it as committed; the first failure ends the extra steps of the whole former
 * group and the player's remaining items for the tick. The rules A to F above apply to these plans with these
 * exceptions; in B and C, "carries a player" means a group carrying a player that does not lead the entity's own plan.
 *
 * <p><b>F. Phases at the snapshot.</b> A phase belongs to the clock of a root group. A stored phase is kept only if, at
 * this snapshot, the entity is a root, has no player in its group (a player group's clock is its player's, G), is not
 * removed, is in this level and a field covers
 * its feet: the same rule for entities in the tick list (where it is exactly "has a plan as its root") and outside it
 * (a parked root that is still covered keeps its phase without accruing; one that is outside every field loses it).
 * On a tick without plans (the game not running normally) the rule is checked directly for every entity, so a frozen
 * root keeps its phase unchanged.
 * Phases are kept in memory only (never saved), carried across ticks and rate changes, and also released when the
 * entity leaves the level ({@link EntityLeaveLevelEvent}: removal, unload, dimension change) or when the level's index
 * becomes empty.
 *
 * <p><b>H. Own time (unit W4d, rule E2).</b> Every non-player living entity has an own-time offset ({@link OwnTime}).
 * The dispatch rule adds one to it right before allowing a step to an entity that has already stepped this tick (any
 * step after its first, root or rider), and {@link #hold} subtracts one, once per tick, when a planned entity with
 * allowance 0 has its round-one call skipped or refused (a slow field holds it). So its own time
 * ({@code getGameTime() + offset}) advances by exactly one per step. Nothing else changes the offset; an entity that is
 * never held and never takes a second step in a tick keeps it as it is.
 *
 * <p>Server thread only.
 */
public final class LevelStepper {
    /** The round of vanilla's entity loop, and of any dispatch outside the extra rounds. */
    private static final int ROUND_ONE = 1;

    private static final byte UNRESOLVED = 0;
    private static final byte COMMITTED = 1;

    /** Test hook: told of every step the dispatch rule allows. */
    @FunctionalInterface
    public interface DispatchObserver {
        /** {@code entity} has just been allowed a step in round {@code round} (1, or 2 and up). */
        void dispatched(Entity entity, int round);
    }

    /** Normally null; set only by tests. */
    private static DispatchObserver dispatchObserver;

    /** The plan of one snapshot group for one tick. Pooled. */
    private static final class Plan {
        Entity root;
        /** Previewed steps of this tick. */
        int steps;
        /** Previewed phase after this tick, stored when the plan is committed. */
        int nextPhase;
        byte state;
        /**
         * Unit W3c: non-null for a plan led by the only player of a player group. Its steps are that player's decision,
         * known only when the plan is resolved ({@link #resolvePlayerPlan}); the root stores no phase.
         */
        ServerPlayer player;
        /** Unit W3c, rule R7: the player left the group (or the group changed) after the snapshot or the commit. */
        boolean broken;
    }

    /** Per-tick record of an entity that has a plan (the snapshot root or one of its passengers). Pooled. */
    private static final class Member {
        /** The entity; cleared when the tick ends. */
        Entity entity;
        Plan plan;
        /** The last round in which this entity stepped this tick; 0 if none. */
        int lastRound;
        /** Whether it has its slot in the scheduler's entity group this tick. */
        boolean queued;
        /** Unit W4d, rule E2: whether this tick's "held by a slow field" ({@code offset -= 1}) has been applied. */
        boolean held;
        /**
         * Unit W3d: non-null for a stepped player's slot in the entity group (its level-path item {@code L_r} of each
         * round, at its place in the entity order). Such a record has no plan and is not in {@link #members}.
         */
        ServerPlayer player;
    }

    private final ServerLevel level;
    private final StepLevel access;
    private final RoundScheduler scheduler = new RoundScheduler();
    private final RoundScheduler.Group<Member> entities;
    /** Unit W4a: the block-entity phase group, added to the scheduler after the entity group. */
    private final BlockEntityStepper blockEntities;
    /** Unit W4b: the random-tick phase group (vanilla: random ticks after scheduled ticks, before entities). */
    private final RandomTickStepper randomTicks;
    /** Unit W4c: the scheduled-block and scheduled-fluid phase groups, the scheduler's first two. */
    private final ScheduledTickStepper scheduledTicks;
    /** Unit W4c, rule S6: the block-event phase group, after random ticks and before entities. */
    private final BlockEventStepper blockEvents;
    /** Unit W3d, rule P2: the players' phase group, the scheduler's first. */
    private final PlayerRounds players;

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

    /** Steps allowed in round one to entities with a plan, this tick (reset when the next tick begins). */
    private int plannedRoundOneDispatches;
    /** Steps allowed in rounds 2 and up, this tick (reset when the next tick begins). */
    private int extraDispatches;
    /** Unit W3d, fix C: whether a player's living step {@code P_(r-1)} is running from the players' group. */
    private boolean livingStep;

    /** Unit W5a, rule O1: the clock the extra rounds are timed with, in nanoseconds. Replaced only by tests. */
    private static LongSupplier clock = System::nanoTime;
    /** Unit W5a, rule O1: time spent in this level's extra rounds since {@link #checkOverload} last took it. */
    private long extraRoundNanos;
    /** Unit W5a, rule O2: this level's overload window; lives and dies with the stepper (with the level's fields). */
    private final OverloadGuard overload = new OverloadGuard();

    private LevelStepper(ServerLevel level) {
        this.level = level;
        this.access = (StepLevel) level;
        // Phase groups in vanilla's order (W4c, rule S9): scheduled blocks, scheduled fluids, random ticks, block
        // events, entities, block entities (then the late block-entity tickers of rule S10). W3d, rule P2: the
        // players' group comes first: a player's living step of the previous round, before anything else of the round
        // (vanilla runs a player's living step after the level tick). The player's level-path item of the round runs
        // from its slot in the entities' group, at its place in the entity order.
        this.players = new PlayerRounds(level, scheduler, this);
        this.scheduledTicks = new ScheduledTickStepper(level, scheduler);
        this.randomTicks = new RandomTickStepper(level, scheduler);
        this.blockEvents = new BlockEventStepper(level, scheduler, scheduledTicks);
        this.entities = scheduler.addGroup("entities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Member target) {
                return LevelStepper.this.stillEligible(target);
            }

            @Override
            public void step(Member target) {
                LevelStepper.this.extraStep(target);
            }
        });
        this.blockEntities = new BlockEntityStepper(level, scheduler);
    }

    /** Unit W4a: this level's block-entity stepper (the scheduler's second phase group). */
    BlockEntityStepper blockEntities() {
        return blockEntities;
    }

    /** Unit W4b: this level's random-tick stepper. */
    RandomTickStepper randomTicks() {
        return randomTicks;
    }

    /** Unit W4c: this level's scheduled-tick stepper. */
    ScheduledTickStepper scheduledTicks() {
        return scheduledTicks;
    }

    /** Unit W4c: block events run in extra rounds in {@code level}'s current (or last) tick; 0 without a stepper. */
    public static int extraBlockEvents(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? 0 : stepper.blockEvents.ran();
    }

    /**
     * Unit W3d, rule P7: gives {@code player}, whose final decision this tick is {@code steps} (2 or more) steps, its
     * slots for this tick's extra rounds in the level it is in: one in the players' group (its living steps, at the
     * start of each round) and one in the entities' group, added now, so at the player's place in vanilla's entity
     * order relative to the other stepped entities (its level-path items). Called once per tick from the player's level
     * path, during the entity loop (before the rounds start). False if the level has no stepper or the scheduler
     * refuses (rounds running): the player's remaining items then all run on the connection path.
     */
    public static boolean addPlayer(ServerPlayer player, int steps) {
        LevelStepper stepper = ((StepLevel) player.serverLevel()).localtime$stepper();
        if (stepper == null || stepper.scheduler.isRunning() || steps < 2) {
            return false;
        }
        if (player.isPassenger()) {
            // W3c, rule R5: a riding player's L_r runs at its place among its group's passengers, from its root's
            // dispatch (mayStepPassenger), not from a slot of its own.
            return stepper.players.add(player, steps);
        }
        Member slot = stepper.newRecord();
        slot.entity = player;
        slot.plan = null;
        slot.lastRound = 0;
        slot.queued = true;
        slot.player = player;
        return stepper.players.add(player, steps) && stepper.entities.add(slot, steps);
    }

    /**
     * Unit W3d, fix C: the round a tick scheduled now in {@code level} belongs to (rule S4): the running extra round,
     * except while a player's living step {@code P_(r-1)} runs from the players' group, which belongs to step r - 1;
     * {@link RoundScheduler#NOT_RUNNING} while no extra round runs or without a stepper.
     */
    public static int schedulingRound(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        if (stepper == null) {
            return RoundScheduler.NOT_RUNNING;
        }
        int r = stepper.scheduler.currentRound();
        return r != RoundScheduler.NOT_RUNNING && stepper.livingStep ? r - 1 : r;
    }

    /**
     * The extra round {@code level} is running now (2 or more), from any step of it (entity, block entity, scheduled
     * tick, ...); {@link RoundScheduler#NOT_RUNNING} while no extra round runs (round one) or without a stepper. Unlike
     * {@link #schedulingRound} it is not shifted during a player's living step. Used by {@code EntityPistonPushMixin}.
     */
    public static int runningRound(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? RoundScheduler.NOT_RUNNING : stepper.scheduler.currentRound();
    }

    /** Called by the players' group around a living step (fix C). */
    void beginLivingStep() {
        livingStep = true;
    }

    void endLivingStep() {
        livingStep = false;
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
                stepper.scheduledTicks.dispose(); // W4c, S8: no hook stays attached to the level's queues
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

    /**
     * Steps allowed in rounds 2 and up in {@code level}'s current (or, between ticks, last) tick: real simulation
     * dispatches, unlike the scheduler's count of slots run. 0 without a stepper. For profiling and diagnostics.
     */
    public static int extraDispatches(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? 0 : stepper.extraDispatches;
    }

    /**
     * Steps allowed in round one to entities with a plan in {@code level}'s current (or, between ticks, last) tick. 0
     * without a stepper. For profiling and diagnostics.
     */
    public static int plannedRoundOneDispatches(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? 0 : stepper.plannedRoundOneDispatches;
    }

    /** Sets (or, with {@code null}, removes) the test observer of allowed steps. Server thread only. */
    public static void setDispatchObserver(DispatchObserver observer) {
        dispatchObserver = observer;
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
        plannedRoundOneDispatches = 0;
        extraDispatches = 0;
        // Rule A: while the game is not running normally (/tick freeze) no plan is made, so every entity is exactly
        // vanilla for this tick and nothing can commit a clock or take a slot.
        boolean planned = level.tickRateManager().runsNormally();
        if (planned) {
            try {
                access.localtime$forEachInTickList(snapshotRoot);
            } catch (UnsupportedOperationException e) {
                // The tick list is being iterated: this was called from inside an entity loop, which D19 rules out.
                // Without a plan every entity is ordinary this tick.
                resetTick();
                planned = false;
                LocalTime.LOGGER.error("LocalTime: level tick began inside the entity loop; no field applies this tick",
                        e);
            }
        }
        dropStalePhases(planned);
        blockEntities.begin(index);
        randomTicks.begin(index, blockEntities); // after the field clocks have advanced
        scheduledTicks.begin(index, blockEntities); // W4c: also after the field clocks have advanced
        blockEvents.begin();
    }

    /** Forgets this tick's plans and members; pooled records drop their entity references. */
    private void resetTick() {
        if (memberCount == 0 && planCount == 0) {
            return;
        }
        members.clear();
        for (int i = 0; i < planCount; i++) {
            Plan p = planPool.get(i);
            p.root = null;
            p.player = null;
        }
        planCount = 0;
        for (int i = 0; i < memberCount; i++) {
            Member m = memberPool.get(i);
            m.plan = null;
            m.entity = null;
            m.player = null;
        }
        memberCount = 0;
    }

    /** The snapshot of one tick-list entity: makes a plan for its group if it is a covered root without a player. */
    private void snapshotRoot(Entity entity) {
        if (entity.isPassenger() || entity.isRemoved() || entity instanceof Player || entity instanceof PartEntity<?>) {
            return;
        }
        ServerPlayer leader = null;
        if (entity.isVehicle() && hasPlayerPassenger(entity)) {
            // W3c, rule R1: a player group follows its player's decision; any other group with a player is ordinary.
            leader = PlayerStepper.soloRiderOf(entity);
            if (leader == null) {
                return;
            }
        }
        Field field = index.resolve(entity.getX(), entity.getY(), entity.getZ());
        if (field == null) {
            return; // ordinary: no plan
        }
        Plan plan = planCount < planPool.size() ? planPool.get(planCount) : addPlan();
        planCount++;
        plan.root = entity;
        plan.player = leader;
        plan.broken = false;
        plan.state = UNRESOLVED;
        if (leader == null) {
            int rate = field.rateQuarters();
            int phase = phases.getInt(entity);
            plan.steps = StepClock.steps(phase, rate);
            plan.nextPhase = StepClock.nextPhase(phase, rate);
        } else {
            // W3c, rule R2: the player's decision (PlayerStepper.beginTick makes it right after this walk, from the
            // same field at this root's feet), committed when the plan is resolved. Until then one step.
            plan.steps = 1;
            plan.nextPhase = 0;
        }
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

    /** A pooled per-tick record, cleared by {@link #resetTick}. */
    private Member newRecord() {
        Member m;
        if (memberCount < memberPool.size()) {
            m = memberPool.get(memberCount);
        } else {
            m = new Member();
            memberPool.add(m);
        }
        memberCount++;
        return m;
    }

    private void addMember(Entity entity, Plan plan) {
        Member m = newRecord();
        m.player = null;
        m.entity = entity;
        m.plan = plan;
        m.lastRound = 0;
        m.queued = false;
        m.held = false;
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
     * Rule F: keeps a stored phase only if, at this snapshot, the entity is a root without a player in its group, not
     * removed, in this level and covered by a field at its feet. For an entity in the tick list that is exactly "the
     * snapshot made a plan with it as root"; for one outside the tick list it is checked here ({@link FieldIndex#resolve}
     * loads nothing). When {@code planned} is false (no plan was made this tick: the game is not running normally, or
     * the walk failed) the rule is checked here for every entity, so stored phases survive a freeze unchanged.
     */
    private void dropStalePhases(boolean planned) {
        if (phases.isEmpty()) {
            return;
        }
        ObjectIterator<Reference2IntMap.Entry<Entity>> it = phases.reference2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            Entity e = it.next().getKey();
            boolean keep;
            Member m = planned ? members.get(e) : null;
            if (m != null) {
                keep = m.plan.root == e && m.plan.player == null; // W3c: a player group's clock is its player's
            } else if (e.isRemoved() || e.level() != level || (planned && access.localtime$isInTickList(e))) {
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

    /** Round one (rule D): runs or skips vanilla's own body for one entity vanilla visits. Records no step. */
    private void roundOne(Entity entity) {
        Consumer<Entity> vanilla = vanillaBody;
        if (scheduler.isRunning() || entity.isRemoved() || entity instanceof PartEntity<?>) {
            vanilla.accept(entity); // vanilla does nothing for these; part entities are never ticked by this loop
            return;
        }
        Member m = members.get(entity);
        if (m != null && m.plan.player != null && level.tickRateManager().runsNormally()) {
            roundOnePlayerGroup(entity, m, vanilla);
            return;
        }
        if (m == null || !level.tickRateManager().runsNormally() || ordinaryNow(entity, m)) {
            // No plan, frozen after the snapshot, or its own snapshot group now carries a player: vanilla's body,
            // which the dispatch rule limits; nothing is committed or queued here.
            vanilla.accept(entity);
            return;
        }
        Plan plan = m.plan;
        if (plan.steps == 0) {
            if (isRiding(entity) || plan.root != entity) {
                hold(m);
                skipStep(entity);
            } else if (eligible(entity)) {
                if (plan.state == UNRESOLVED) {
                    commit(plan); // vanilla would dispatch it now: its zero is consumed without any callback
                }
                hold(m);
                skipStep(entity);
            } else {
                vanilla.accept(entity); // vanilla's policy for a frozen or out-of-range entity; nothing committed
            }
            return;
        }
        queue(m);
        if (!isRiding(entity) && m.lastRound >= ROUND_ONE) {
            // Already stepped in round one (as a rider, before it was dismounted): no second despawn check.
            skipStep(entity);
            return;
        }
        vanilla.accept(entity);
    }

    /**
     * Unit W3c: round one for a member of a plan led by a player. The first visit of any member resolves the plan
     * (rule R2: the player's decision is committed here, before the root's vanilla tick). On a 0-step tick every member
     * is skipped (rule R3: only the discard rule). Otherwise it is treated as a member of any plan: a slot for rounds 2
     * and up if the steps are 2 or more (not for the player, whose level-path items run at its passenger place, rule
     * R5) and vanilla's body.
     */
    private void roundOnePlayerGroup(Entity entity, Member m, Consumer<Entity> vanilla) {
        Plan plan = m.plan;
        resolvePlayerPlan(plan);
        if (plan.steps == 0) {
            hold(m);
            skipStep(entity);
            return;
        }
        if (entity != plan.player) {
            queue(m);
        }
        if (!isRiding(entity) && m.lastRound >= ROUND_ONE) {
            skipStep(entity); // already stepped in round one (as a rider, before it was dismounted)
            return;
        }
        vanilla.accept(entity);
    }

    /**
     * Unit W3c, rule R2: resolves a plan led by a player, once. If the player still rides the plan's root, the player's
     * decision is committed now ({@link PlayerStepper#useGroupDecision}) and becomes the plan's steps for every
     * member; otherwise (it left the group after the snapshot) the group is ordinary this tick (one step) and the
     * player's own decision is left to its own first use. No phase is stored for the root.
     */
    private void resolvePlayerPlan(Plan plan) {
        if (plan.state != UNRESOLVED) {
            return;
        }
        plan.state = COMMITTED;
        ServerPlayer p = plan.player;
        if (!plan.root.isRemoved() && p.level() == level && p.getRootVehicle() == plan.root) {
            plan.steps = PlayerStepper.useGroupDecision(p);
        } else {
            plan.steps = 1;
            plan.broken = true;
        }
    }

    /**
     * Unit W3c, rule R7: whether the player group of {@code plan} is still as it was committed, for a step in rounds 2
     * and up: the root is not removed, not dead or dying and in this level, and the player still rides it as committed
     * ({@link PlayerStepper#ridesAsCommitted}). The first failure is final for the tick and stops the player's
     * remaining items.
     */
    private boolean groupIntact(Plan plan) {
        if (plan.broken || plan.state == UNRESOLVED) {
            return false;
        }
        Entity root = plan.root;
        boolean ok = !root.isRemoved()
                && root.level() == level
                && !(root instanceof LivingEntity living && living.isDeadOrDying())
                && PlayerStepper.ridesAsCommitted(plan.player, root, level);
        if (!ok) {
            plan.broken = true;
            PlayerStepper.stopItems(plan.player);
        }
        return ok;
    }

    /** Gives {@code m}'s entity its slot for rounds 2 and up, once per tick, if its allowance is 2 or more. */
    private void queue(Member m) {
        if (!m.queued && m.plan.steps >= 2) {
            m.queued = true;
            entities.add(m, m.plan.steps);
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
     * Unit W4d, rule E2: {@code m}'s entity takes no step this tick because a slow field holds it (its allowance is 0):
     * its own-time offset goes down by one, once per tick, so its own time stands still. Players are not adjusted.
     */
    private static void hold(Member m) {
        if (!m.held) {
            m.held = true;
            OwnTime.shift(m.entity, -1L);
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

    /**
     * Rule B: whether {@code entity} is ordinary now, that is its current root vehicle is its own plan's root and
     * carries a player at any depth.
     */
    private static boolean ordinaryNow(Entity entity, Member m) {
        Entity root = entity.getRootVehicle();
        return root == m.plan.root && root.isVehicle() && hasPlayerPassenger(root);
    }

    /** Whether the group whose root vehicle is {@code root} carries a player: the root is one, or one rides it. */
    private static boolean carriesPlayer(Entity root) {
        return root instanceof Player || (root.isVehicle() && hasPlayerPassenger(root));
    }

    /** Whether vanilla's loop would really tick the root group {@code root} now (requirement list of W1b, item 7). */
    private boolean eligible(Entity root) {
        return eligibleIgnoringPlayers(root)
                // W1b: a root carrying a player takes no planned step (W3c: unless its plan is led by that player).
                && !(root.isVehicle() && hasPlayerPassenger(root));
    }

    /** {@link #eligible} without the player check: for the root of a plan led by a player (unit W3c). */
    private boolean eligibleIgnoringPlayers(Entity root) {
        return !root.isRemoved()
                && root.level() == level
                && !root.isPassenger()
                && !(root instanceof Player)
                && access.localtime$isInTickList(root)
                && !level.tickRateManager().isEntityFrozen(root)
                // The same chunk-ticket lookup vanilla's loop uses; it never loads a chunk.
                && level.getChunkSource().chunkMap.getDistanceManager()
                        .inEntityTickingRange(root.chunkPosition().toLong());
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
     * Whether {@code entity} may take a step now as a root (rule C). Called by the mixin at the head of
     * {@code ServerLevel.tickNonPassenger}; false cancels that call, which also withholds the entity's riders. When this
     * returns true for an entity with a plan, the step is recorded as taken in the current round.
     */
    public boolean mayTickNonPassenger(Entity entity) {
        return mayDispatch(entity);
    }

    /**
     * Whether {@code passenger} may take a step now as a passenger of {@code vehicle} (rule C). Called by the mixin at
     * the head of {@code ServerLevel.tickPassenger}; false cancels that call, which also withholds the passenger's own
     * riders. When this returns true for an entity with a plan, the step is recorded as taken in the current round.
     */
    public boolean mayStepPassenger(Entity vehicle, Entity passenger) {
        if (passenger.isRemoved() || passenger.getVehicle() != vehicle
                || !(passenger instanceof Player || access.localtime$isInTickList(passenger))) {
            return true; // vanilla does not tick it (it stops riding, or does nothing): leave that to vanilla
        }
        int round = currentRound();
        if (round != ROUND_ONE && passenger instanceof ServerPlayer player) {
            Member m = members.get(player);
            if (m != null && m.plan.player == player) {
                // W3c, rule R5: never the player's rideTick again (ServerPlayer.tick runs once per server tick, as in
                // vanilla); at its place among the passengers: its L_r, then vanilla's seating of it on its vehicle.
                if (mayDispatch(player)) {
                    if (PlayerStepper.itemDue(player, level, round, false)) {
                        PlayerStepper.runItem(player, level, round, false);
                    }
                    // As ServerPlayer.rideTick does around its own seating: the distance the seat moved in this step
                    // counts for the riding statistics (a cart or other vehicle the server moves). A mount the client
                    // moves does not move here, and its distance is credited in handleMoveVehicle.
                    double x = player.getX();
                    double y = player.getY();
                    double z = player.getZ();
                    vehicle.positionRider(player);
                    player.checkRidingStatistics(player.getX() - x, player.getY() - y, player.getZ() - z);
                }
                return false;
            }
        }
        return mayDispatch(passenger);
    }

    /**
     * The dispatch rule (C), shared by the root and the passenger dispatch.
     *
     * <p>Scope: it applies to every call of {@code tickNonPassenger} or {@code tickPassenger} in this level, by vanilla
     * or by any other caller, while this tick's plans exist, that is from {@link #beginTick} until the end of
     * {@link #runExtraRounds()} (or, if the level did not tick entities, until the next {@link #beginTick}). Afterwards
     * no entity has a plan and every call is vanilla's (allowed, as round one).
     */
    private boolean mayDispatch(Entity e) {
        int round = currentRound();
        Member m = members.get(e);
        if (m == null) {
            if (round != ROUND_ONE) {
                return false; // no plan: vanilla in round one, never in rounds 2 and up
            }
            observe(e, ROUND_ONE);
            return true;
        }
        Plan plan = m.plan;
        int cap; // the highest round in which e may step now
        if (!level.tickRateManager().runsNormally()) {
            cap = ROUND_ONE; // C1: frozen after the snapshot: ordinary, nothing committed
        } else if (plan.player != null) {
            // W3c: a plan led by a player. Round one: resolved now at the latest (another caller may dispatch before
            // vanilla's loop visits a member), then at most one step, none on a 0-step tick. Rounds 2 and up: only
            // while the group is intact (rule R7), and not for a member now in another group that carries a player.
            if (round == ROUND_ONE) {
                resolvePlayerPlan(plan);
                cap = Math.min(plan.steps, ROUND_ONE);
            } else {
                if (!groupIntact(plan)) {
                    return false;
                }
                Entity root = e.getRootVehicle();
                if (root != plan.root && carriesPlayer(root)) {
                    return false;
                }
                cap = plan.steps;
            }
        } else {
            Entity root = e.getRootVehicle();
            if (carriesPlayer(root)) {
                // C2: its current group carries a player: nothing committed, never a step in rounds 2 and up.
                if (round != ROUND_ONE) {
                    return false;
                }
                // Round one: its own snapshot group is ordinary; anywhere else it keeps its snapshot cap (0 or 1).
                cap = root == plan.root ? ROUND_ONE : Math.min(plan.steps, ROUND_ONE);
            } else {
                if (plan.root == e && plan.state == UNRESOLVED) {
                    commit(plan); // I4: vanilla is really dispatching the plan's own root now
                }
                cap = plan.steps;
            }
        }
        if (cap == 0 && round == ROUND_ONE) {
            hold(m); // W4d, E2: a slow field holds it this tick (its allowance is 0)
        }
        if (cap < round || m.lastRound >= round) {
            return false;
        }
        if (m.lastRound != 0) {
            OwnTime.shift(e, 1L); // W4d, E2: before each step after the first of this tick
        }
        m.lastRound = round;
        if (round == ROUND_ONE) {
            plannedRoundOneDispatches++;
        } else {
            extraDispatches++;
        }
        observe(e, round);
        return true;
    }

    private static void observe(Entity e, int round) {
        DispatchObserver o = dispatchObserver;
        if (o != null) {
            o.dispatched(e, round);
        }
    }

    /** Runs rounds 2 and up. Called by the mixin right after {@code tickBlockEntities()}. */
    public void runExtraRounds() {
        if (scheduler.isRunning()) {
            return; // re-entrant call from inside a step: refused, the running rounds continue
        }
        // W5a, rule O1: the wall-clock time of the whole call when extra rounds run (every group, and the rebase and
        // end of tick below), exceptions included; nothing when no extra round runs.
        long start = 0L;
        boolean timed = false;
        try {
            if (scheduler.pending() > 0) {
                start = clock.getAsLong();
                timed = true;
                ProfilerFiller profiler = level.getProfiler();
                profiler.push("localtimeExtraRounds");
                try {
                    scheduler.runExtraRounds();
                } finally {
                    profiler.pop();
                }
            }
        } finally {
            try {
                // W4c, S5: after the scheduler has returned from the last round, so after everything any group
                // scheduled; gated on this tick's driver, never on the tick-rate manager read now (finding F3).
                scheduledTicks.rebase();
            } finally {
                blockEntities.endTick();
                vanillaBody = null;
                resetTick();
                if (timed) {
                    extraRoundNanos += clock.getAsLong() - start;
                }
            }
        }
    }

    /**
     * Unit W5a, rules O1, O2 and O4: called once per level tick from {@link FieldManager}'s tick start, before the
     * level's index is built. Feeds the time {@code level}'s extra rounds took in its previous tick (0 if none ran) to the
     * level's {@link OverloadGuard} and returns the window's average in nanoseconds if that trips it, otherwise -1. A
     * level without a stepper (no field in its last tick) has no window: -1 at the cost of one null check.
     */
    public static long checkOverload(ServerLevel level, long budgetNanos) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        if (stepper == null) {
            return -1L;
        }
        long sample = stepper.extraRoundNanos;
        stepper.extraRoundNanos = 0L;
        return stepper.overload.record(sample, budgetNanos);
    }

    /**
     * Test hook (W5a, rule O1): replaces the clock the extra rounds are timed with (nanoseconds); {@code null} restores
     * {@link System#nanoTime}.
     */
    public static void setClockForTests(LongSupplier source) {
        clock = source == null ? System::nanoTime : source;
    }

    /**
     * The recheck before every extra round of a slot (rule E): false drops the slot for the rest of the tick, so only
     * permanent reasons answer false. Whether the entity can step in this round is decided by {@link #extraStep} and,
     * finally, by the dispatch rule.
     */
    private boolean stillEligible(Member m) {
        if (m.player != null) {
            // W3d: a stepped player's level-path item of this round, checked against its committed decision.
            return PlayerStepper.itemDue(m.player, level, currentRound(), false);
        }
        Entity entity = m.entity;
        return entity != null
                && m.plan.steps >= currentRound()
                && !entity.isRemoved()
                && entity.level() == level;
    }

    /** One entity's slot in an extra round (rule E). Records nothing; may do nothing; the slot is kept either way. */
    private void extraStep(Member m) {
        if (m.player != null) {
            PlayerStepper.runItem(m.player, level, currentRound(), false); // W3d: L_r at the player's place
            return;
        }
        Entity entity = m.entity;
        if (m.plan.player != null) {
            extraStepInPlayerGroup(m);
            return;
        }
        if (!level.tickRateManager().runsNormally() || carriesPlayer(entity.getRootVehicle())) {
            return; // frozen after the snapshot, or its group carries a player: no step in rounds 2 and up
        }
        if (isRiding(entity)) {
            // As vanilla's loop does for a passenger: its despawn check; vanilla's body returns at the vehicle check.
            // Its step, if any, comes from its vehicle through tickPassenger. If a callback makes it a root, vanilla's
            // root dispatch reaches the dispatch rule.
            if (access.localtime$isInTickList(entity)) {
                vanillaBody.accept(entity);
            }
            return;
        }
        if (m.lastRound >= currentRound()) {
            return; // already stepped in this round, as a rider
        }
        if (eligible(entity)) {
            vanillaBody.accept(entity); // the step is claimed, or refused, at vanilla's dispatch
        }
    }

    /**
     * Unit W3c, rule R5: the slot of a member of a plan led by a player, in an extra round. Nothing while the game is
     * frozen, the group is no longer intact (rule R7) or the member is now in another group carrying a player.
     * Otherwise as for any planned member: a rider gets vanilla's body (its despawn check), a root that has not stepped
     * in this round and that vanilla's loop would tick gets vanilla's body, whose dispatch rule claims the step.
     */
    private void extraStepInPlayerGroup(Member m) {
        Entity entity = m.entity;
        if (!level.tickRateManager().runsNormally() || !groupIntact(m.plan)) {
            return;
        }
        Entity root = entity.getRootVehicle();
        if (root != m.plan.root && carriesPlayer(root)) {
            return;
        }
        if (isRiding(entity)) {
            if (access.localtime$isInTickList(entity)) {
                vanillaBody.accept(entity);
            }
            return;
        }
        if (m.lastRound >= currentRound()) {
            return;
        }
        if (eligibleIgnoringPlayers(entity)) {
            vanillaBody.accept(entity);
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
