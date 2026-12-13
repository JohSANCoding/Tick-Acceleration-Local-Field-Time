package localfieldtime.step;

import java.util.function.LongSupplier;
import localfieldtime.LocalFieldTime;
import localfieldtime.field.FieldIndex;
import localfieldtime.field.FieldManager;
import localfieldtime.field.TickDriver;
import localfieldtime.step.block.BlockEntityStepper;
import localfieldtime.step.entity.EntityStepper;
import localfieldtime.step.player.PlayerRounds;
import localfieldtime.step.world.BlockEventStepper;
import localfieldtime.step.world.RandomTickStepper;
import localfieldtime.step.world.ScheduledTickStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The per-level coordinator of stepping: owns the level's one {@link RoundScheduler} and its phase groups in vanilla's
 * order, starts them at the snapshot, runs rounds 2 and up and times them for overload protection. A level has one
 * only while its field index is non-empty; otherwise the hooks see {@code null} and leave vanilla untouched.
 * Server thread only.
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
    private final EntityStepper entities;
    private final BlockEntityStepper blockEntities;
    private final RandomTickStepper randomTicks;
    private final ScheduledTickStepper scheduledTicks;
    private final BlockEventStepper blockEvents;
    private final PlayerRounds players;

    /** Whether a player's living step of the previous round is running from the players' group. */
    private boolean livingStep;

    /** The clock the extra rounds are timed with, in nanoseconds. Replaced only by tests. */
    private static LongSupplier clock = System::nanoTime;
    /** Time spent in this level's extra rounds since {@link #checkOverload} last took it. */
    private long extraRoundNanos;
    /** This level's overload window; it lives and dies with the stepper. */
    private final OverloadGuard overload = new OverloadGuard();

    private LevelStepper(ServerLevel level) {
        this.level = level;
        // Construction order is the phase-group order: players (the previous round's living step, since vanilla runs
        // it after the level tick), scheduled blocks, scheduled fluids, random ticks, block events, entities (with each
        // fast player's level-path work at its place in the entity order), block entities, late block entities.
        this.players = new PlayerRounds(level, scheduler, this);
        this.scheduledTicks = new ScheduledTickStepper(level, scheduler);
        this.randomTicks = new RandomTickStepper(level, scheduler);
        this.blockEvents = new BlockEventStepper(level, scheduler, scheduledTicks);
        this.entities = new EntityStepper(level, scheduler, players);
        this.blockEntities = new BlockEntityStepper(level, scheduler);
    }

    public EntityStepper entities() {
        return entities;
    }

    public BlockEntityStepper blockEntities() {
        return blockEntities;
    }

    public RandomTickStepper randomTicks() {
        return randomTicks;
    }

    public ScheduledTickStepper scheduledTicks() {
        return scheduledTicks;
    }

    /** Block events run in extra rounds in {@code level}'s current (or last) tick; 0 without a stepper. */
    public static int extraBlockEvents(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        return stepper == null ? 0 : stepper.blockEvents.ran();
    }

    /**
     * Gives {@code player}, whose decision this tick is {@code steps} (2 or more), its slots for the extra rounds: one
     * in the players' group and one in the entities' group at its place in the entity order. Called from the player's
     * level path during the entity loop; does nothing without a stepper or while rounds run.
     */
    public static void addPlayer(ServerPlayer player, int steps) {
        LevelStepper stepper = ((StepLevel) player.level()).localfieldtime$stepper();
        if (stepper == null || stepper.scheduler.isRunning()) {
            return;
        }
        stepper.entities.addPlayer(player, steps);
    }

    /**
     * The round a tick scheduled now in {@code level} belongs to: the running extra round, or one less while a player's
     * living step of the previous round runs; {@link RoundScheduler#NOT_RUNNING} outside extra rounds or without a
     * stepper.
     */
    public static int schedulingRound(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        if (stepper == null) {
            return RoundScheduler.NOT_RUNNING;
        }
        int r = stepper.scheduler.currentRound();
        return r != RoundScheduler.NOT_RUNNING && stepper.livingStep ? r - 1 : r;
    }

    /**
     * The extra round {@code level} is running now (2 or more), not shifted during a living step;
     * {@link RoundScheduler#NOT_RUNNING} in round one or without a stepper.
     */
    public static int runningRound(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        return stepper == null ? RoundScheduler.NOT_RUNNING : stepper.scheduler.currentRound();
    }

    /** Called by the players' group around a living step. */
    public void beginLivingStep() {
        livingStep = true;
    }

    public void endLivingStep() {
        livingStep = false;
    }

    /** The {@link TickDriver} handed to {@link FieldManager#registerEvents} from the mod constructor. */
    public static TickDriver tickDriver() {
        return new StepTickDriver();
    }

    /** Registers the game-bus listeners. Called once from the mod constructor, after {@link FieldManager}'s. */
    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, LevelStepper::onLeave);
    }

    /**
     * Starts {@code level}'s tick with the index {@link FieldManager} has just built for it, from its
     * {@code LevelTickEvent.Pre} callback. An empty index drops the level's stepper and all its state.
     */
    public static void beginTick(ServerLevel level, FieldIndex index) {
        StepLevel access = (StepLevel) level;
        LevelStepper stepper = access.localfieldtime$stepper();
        if (index.isEmpty()) {
            if (stepper != null) {
                stepper.scheduledTicks.dispose(); // no hook may stay attached to the level's queues
                access.localfieldtime$setStepper(null); // drops every phase and all per-tick state of this level
            }
            return;
        }
        if (stepper == null) {
            stepper = new LevelStepper(level);
            access.localfieldtime$setStepper(stepper);
        }
        stepper.begin(index);
    }

    /** The phase (0 to 3) stored for {@code entity} in {@code level}; 0 if none. For tests and diagnostics. */
    public static int phaseOf(ServerLevel level, Entity entity) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        return stepper == null ? 0 : stepper.entities.phaseOf(entity);
    }

    /** Whether {@code level} currently has a stepper (a non-empty index this tick). For tests and diagnostics. */
    public static boolean isActive(ServerLevel level) {
        return ((StepLevel) level).localfieldtime$stepper() != null;
    }

    /**
     * Entity steps allowed in rounds 2 and up in {@code level}'s current (or last) tick: real dispatches, unlike the
     * scheduler's count of slots run. 0 without a stepper. For profiling and diagnostics.
     */
    public static int extraDispatches(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        return stepper == null ? 0 : stepper.entities.extraDispatches();
    }

    /** Sets (or, with {@code null}, removes) the test observer of allowed steps. Server thread only. */
    public static void setDispatchObserver(DispatchObserver observer) {
        EntityStepper.setDispatchObserver(observer);
    }

    private void begin(FieldIndex index) {
        if (scheduler.isRunning()) {
            LocalFieldTime.LOGGER.error("Local Field Time: level tick began while extra rounds were running; ignored");
            return;
        }
        scheduler.clear();
        entities.begin(index);
        blockEntities.begin(index);
        randomTicks.begin(index, blockEntities); // after the field clocks have advanced
        scheduledTicks.begin(index, blockEntities); // also after the field clocks have advanced
        blockEvents.begin();
    }

    /** Runs rounds 2 and up. Called by the mixin right after {@code tickBlockEntities()}. */
    public void runExtraRounds() {
        if (scheduler.isRunning()) {
            return; // re-entrant call from inside a step: refused, the running rounds continue
        }
        // Times the whole call when extra rounds run (every group, the rebase, the end of tick), exceptions included.
        long start = 0L;
        boolean timed = false;
        try {
            if (scheduler.pending() > 0) {
                start = clock.getAsLong();
                timed = true;
                ProfilerFiller profiler = Profiler.get();
                profiler.push("localfieldtimeExtraRounds");
                try {
                    scheduler.runExtraRounds();
                } finally {
                    profiler.pop();
                }
            }
        } finally {
            try {
                // After the last round, so after everything any group scheduled. The rebase is gated on this tick's
                // driver, never on the tick-rate manager read now (a freeze arriving mid-tick must not change it).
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
     * Feeds the time {@code level}'s extra rounds took in its previous tick to its {@link OverloadGuard}; returns the
     * window's average in nanoseconds if that trips it, otherwise -1 (also without a stepper). Called once per level
     * tick from {@link FieldManager}'s tick start, before the index is built.
     */
    public static long checkOverload(ServerLevel level, long budgetNanos) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        if (stepper == null) {
            return -1L;
        }
        long sample = stepper.extraRoundNanos;
        stepper.extraRoundNanos = 0L;
        return stepper.overload.record(sample, budgetNanos);
    }

    /** Test hook: replaces the timing clock (nanoseconds); {@code null} restores {@link System#nanoTime}. */
    public static void setClockForTests(LongSupplier source) {
        clock = source == null ? System::nanoTime : source;
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
            if (stepper != null) {
                stepper.entities.forgetPhase(event.getEntity());
            }
        }
    }
}
