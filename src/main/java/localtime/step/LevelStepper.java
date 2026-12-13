package localtime.step;

import java.util.function.LongSupplier;
import localtime.LocalTime;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import localtime.field.TickDriver;
import localtime.step.block.BlockEntityStepper;
import localtime.step.entity.EntityStepper;
import localtime.step.player.PlayerRounds;
import localtime.step.world.BlockEventStepper;
import localtime.step.world.RandomTickStepper;
import localtime.step.world.ScheduledTickStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The per-level coordinator of one {@link ServerLevel}'s stepping (Local-Time.md, pages 2 and 3): it owns the level's
 * one {@link RoundScheduler} and its phase groups in vanilla's order (players, scheduled ticks, random ticks, block
 * events, entities in {@link EntityStepper}, block entities), starts them at the snapshot, runs rounds 2 and up and
 * times them for overload protection. The round logic itself is in the pure {@link RoundScheduler}.
 *
 * <p><b>Lifetime.</b> A level has a stepper only while its field index is non-empty. {@link #beginTick} is called once
 * per level tick from {@link FieldManager}'s own {@code LevelTickEvent.Pre} callback, right after that tick's index is
 * built (DECISIONS.md, D19), before anything in the level's tick can move an entity. When the index is empty the
 * level's stepper is dropped together with every stored phase, and the hooks in {@code ServerLevelMixin} see
 * {@code null} and leave vanilla untouched (one null check per level tick, per root dispatch and per passenger
 * dispatch, nothing else).
 *
 * <p>Server thread only.
 */
public final class LevelStepper {
    /** Test hook: told of every step the dispatch rule allows. */
    @FunctionalInterface
    public interface DispatchObserver {
        /** {@code entity} has just been allowed a step in round {@code round} (1, or 2 and up). */
        void dispatched(Entity entity, int round);
    }

    private final ServerLevel level;
    private final RoundScheduler scheduler = new RoundScheduler();
    /** The entities' phase group: plans, the dispatch rule, ride groups and player groups. */
    private final EntityStepper entities;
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
        // Phase groups in vanilla's order (W4c, rule S9): scheduled blocks, scheduled fluids, random ticks, block
        // events, entities, block entities (then the late block-entity tickers of rule S10). W3d, rule P2: the
        // players' group comes first: a player's living step of the previous round, before anything else of the round
        // (vanilla runs a player's living step after the level tick). The player's level-path item of the round runs
        // from its slot in the entities' group, at its place in the entity order.
        this.players = new PlayerRounds(level, scheduler, this);
        this.scheduledTicks = new ScheduledTickStepper(level, scheduler);
        this.randomTicks = new RandomTickStepper(level, scheduler);
        this.blockEvents = new BlockEventStepper(level, scheduler, scheduledTicks);
        this.entities = new EntityStepper(level, scheduler, players);
        this.blockEntities = new BlockEntityStepper(level, scheduler);
    }

    /** This level's entity stepper (the scheduler's entities' group); the entity hooks of the mixin call it. */
    public EntityStepper entities() {
        return entities;
    }

    /** Unit W4a: this level's block-entity stepper (the scheduler's second phase group). */
    public BlockEntityStepper blockEntities() {
        return blockEntities;
    }

    /** Unit W4b: this level's random-tick stepper. */
    public RandomTickStepper randomTicks() {
        return randomTicks;
    }

    /** Unit W4c: this level's scheduled-tick stepper. */
    public ScheduledTickStepper scheduledTicks() {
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
     * path, during the entity loop (before the rounds start). Does nothing if the level has no stepper or rounds are
     * running: the player's remaining items then all run on the connection path.
     */
    public static void addPlayer(ServerPlayer player, int steps) {
        LevelStepper stepper = ((StepLevel) player.serverLevel()).localtime$stepper();
        if (stepper == null || stepper.scheduler.isRunning()) {
            return;
        }
        stepper.entities.addPlayer(player, steps);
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
     * {@link #schedulingRound} it is not shifted during a player's living step. Used by {@code EntityMixin}.
     */
    public static int runningRound(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? RoundScheduler.NOT_RUNNING : stepper.scheduler.currentRound();
    }

    /** Called by the players' group around a living step (fix C). */
    public void beginLivingStep() {
        livingStep = true;
    }

    public void endLivingStep() {
        livingStep = false;
    }

    /**
     * The {@link TickDriver} that {@link FieldManager}'s level-tick callback calls; handed to
     * {@link FieldManager#registerEvents} once from the mod constructor.
     */
    public static TickDriver tickDriver() {
        return new StepTickDriver();
    }

    /** Registers the game-bus listeners. Called once from the mod constructor, after {@link FieldManager}'s. */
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
        return stepper == null ? 0 : stepper.entities.phaseOf(entity);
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
        return stepper == null ? 0 : stepper.entities.extraDispatches();
    }

    /** Sets (or, with {@code null}, removes) the test observer of allowed steps. Server thread only. */
    public static void setDispatchObserver(DispatchObserver observer) {
        EntityStepper.setDispatchObserver(observer);
    }

    private void begin(FieldIndex index) {
        if (scheduler.isRunning()) {
            LocalTime.LOGGER.error("Local Time: level tick began while extra rounds were running; ignored");
            return;
        }
        scheduler.clear();
        entities.begin(index);
        blockEntities.begin(index);
        randomTicks.begin(index, blockEntities); // after the field clocks have advanced
        scheduledTicks.begin(index, blockEntities); // W4c: also after the field clocks have advanced
        blockEvents.begin();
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
                entities.endTick();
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

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelStepper stepper = ((StepLevel) level).localtime$stepper();
            if (stepper != null) {
                stepper.entities.forgetPhase(event.getEntity());
            }
        }
    }
}
