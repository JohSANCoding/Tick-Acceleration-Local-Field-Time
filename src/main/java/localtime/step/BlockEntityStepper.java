package localtime.step;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.function.Consumer;
import localtime.field.Field;
import localtime.field.FieldIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The Minecraft-side bridge that steps the block entities of one {@link ServerLevel} on their local clocks
 * (Local-Time.md, page 3, and page 4, "Block entities"). It is owned by the level's {@link LevelStepper}, so it exists
 * exactly while the level's field index is non-empty, and it is the scheduler's second phase group, after entities.
 *
 * <p><b>Targets.</b> A target is one live ticking wrapper of {@code Level.blockEntityTickers} (a chunk's
 * {@code RebindableTickingBlockEntityWrapper}) together with the block entity it is bound to. Any other kind of
 * {@code TickingBlockEntity} a mod may add directly is left to vanilla: one ordinary call per tick, no clock.
 *
 * <p><b>Round one is vanilla's call.</b> {@code LevelBlockEntityTickMixin} conditions vanilla's own
 * {@code ticker.tick()} call in {@code Level.tickBlockEntities} on {@link #roundOne}, which runs after vanilla's
 * removal check, frozen check and {@code shouldTickBlocksAt} check. It decides the ticker's steps for this tick and
 * lets vanilla make the call (one or more steps) or skips it (zero steps at a slow rate). Tickers that earned two or
 * more steps join the scheduler's block-entity group in vanilla's order; {@link LevelStepper#runExtraRounds()} runs
 * rounds 2 and up after {@code tickBlockEntities()}, where every extra step calls the same live wrapper's
 * {@code tick()} (so vanilla's bound-ticker checks, its profiler scope and NeoForge's {@code TimeTracker} and
 * {@code removeErroringBlockEntities} handling all run as in round one).
 *
 * <p><b>Rate assignment.</b> Once per ticker per tick, at the centre of its block, by {@link FieldIndex#resolve} on
 * this tick's index. {@code null} is a final exit: the ticker's clock is discarded and vanilla makes its one ordinary
 * call. The clock ({@link TickerClock}: phase and local elapsed counter) is kept per wrapper and also records the
 * position and block entity it belongs to; a wrapper found bound to a different block entity or position starts a
 * new clock. Clocks are never saved. They are discarded on final exit, swept at the start of each tick once their
 * wrapper is removed (block broken or replaced, chunk unloaded) or rebound to another block entity, and dropped with
 * this object when the level's index becomes empty.
 *
 * <p><b>New tickers wait.</b> A wrapper added to the level ({@code Level.addBlockEntityTicker}) or rebound to a
 * different block entity during this tick takes one ordinary vanilla call this tick (if vanilla visits it) and no
 * extra steps; it is planned from the next tick on.
 *
 * <p><b>Local time.</b> While a planned target takes a step, {@link #localGameTime} answers that step's local time
 * ({@link TickerClock}); the absolute-time adapters (beacon, conduit, daylight detector, trial spawner) read it instead
 * of {@code Level.getGameTime()}, and the hopper adapter reads the step's round ({@link #stepRound},
 * {@link #stepsEarned}). Outside a planned step every adapter sees vanilla's value. {@code Level.getGameTime} itself is
 * never changed. Modded block entities that keep a private clock (a network manager, wall-clock time) are out of scope:
 * they step at their local rate but read their own clocks unchanged.
 *
 * <p>Server thread only.
 */
public final class BlockEntityStepper {
    // The step being taken right now, for the absolute-time adapters. Set only for the duration of one planned step.
    private static Level contextLevel;
    private static long contextTime;
    private static int contextRound = 1;
    private static int contextEarned = 1;
    /** Test and diagnostics hook, called once per block-entity step of a level with a stepper. Normally null. */
    private static Consumer<BlockEntity> observer;

    private final ServerLevel level;
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<Slot> group;
    /** Clock of each ticker inside a field, by live wrapper. Never saved. */
    private final Reference2ObjectOpenHashMap<TickingBlockEntity, Slot> slots = new Reference2ObjectOpenHashMap<>();
    /** Wrappers added or rebound to another block entity during this tick. Cleared every tick. */
    private final ReferenceOpenHashSet<TickingBlockEntity> joined = new ReferenceOpenHashSet<>();
    private FieldIndex index = FieldIndex.EMPTY;

    BlockEntityStepper(ServerLevel level, RoundScheduler scheduler) {
        this.level = level;
        this.scheduler = scheduler;
        this.group = scheduler.addGroup("blockEntities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Slot slot) {
                return BlockEntityStepper.this.stillEligible(slot);
            }

            @Override
            public void step(Slot slot) {
                BlockEntityStepper.this.extraStep(slot);
            }
        });
    }

    /** The block-entity stepper of {@code level}, or {@code null} if it is not a server level with a stepper. */
    public static BlockEntityStepper forLevel(Level level) {
        if (level instanceof StepLevel access) {
            LevelStepper stepper = access.localtime$stepper();
            return stepper == null ? null : stepper.blockEntities();
        }
        return null;
    }

    /** Starts this level's tick with its new index. Called from {@link LevelStepper}'s own begin. */
    void begin(FieldIndex index) {
        this.index = index;
        joined.clear();
        clearContext();
        // Release the clocks of tickers that are gone: removed, replaced, unloaded or rebound to another block entity.
        ObjectIterator<Reference2ObjectMap.Entry<TickingBlockEntity, Slot>> it = slots.reference2ObjectEntrySet()
                .fastIterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (slot.ticker.isRemoved() || TickerViews.blockEntityOf(slot.ticker) != slot.blockEntity) {
                it.remove();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Hooks called by the mixins

    /**
     * Round one, called in place of vanilla's {@code ticker.tick()} call decision: returns whether vanilla makes the
     * call. Vanilla has already checked removal, the tick-rate manager and {@code shouldTickBlocksAt}.
     */
    public boolean roundOne(TickingBlockEntity ticker) {
        clearContext();
        if (scheduler.isRunning()) {
            return true; // never plan from inside a step; vanilla's call goes ahead untouched
        }
        BlockEntity blockEntity = TickerViews.blockEntityOf(ticker);
        if (blockEntity == null) {
            return true; // not a chunk's live wrapper (or bound to nothing): vanilla, no clock
        }
        if (joined.contains(ticker)) {
            notifyObserver(blockEntity);
            return true; // new this tick: one ordinary call, clock untouched, planned from the next tick
        }
        BlockPos pos = ticker.getPos();
        Field field = index.resolve(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (field == null) {
            slots.remove(ticker); // final exit: discard the clock; never feed normal speed into it
            notifyObserver(blockEntity);
            return true;
        }
        long packed = pos.asLong();
        Slot slot = slots.get(ticker);
        if (slot == null || slot.blockEntity != blockEntity || slot.pos != packed) {
            slot = new Slot(ticker, blockEntity, packed);
            slots.put(ticker, slot);
        }
        int steps = slot.clock.advance(field.rateQuarters(), level.getGameTime());
        if (steps == 0) {
            return false; // slow field, no step earned this tick: not ticked at all
        }
        slot.earned = steps;
        slot.taken = 1;
        setContext(level, slot.clock.base(), 1, steps);
        notifyObserver(blockEntity);
        if (steps >= 2) {
            group.add(slot, steps);
        }
        return true;
    }

    /** Called at the end of {@code Level.tickBlockEntities}. */
    public void endRoundOne() {
        clearContext();
    }

    /** Called when vanilla adds {@code ticker} to {@code level}'s ticker list. */
    public static void onTickerAdded(Level level, TickingBlockEntity ticker) {
        BlockEntityStepper stepper = forLevel(level);
        if (stepper != null) {
            stepper.joined.add(ticker);
        }
    }

    /** Called when a chunk's live wrapper is about to be rebound from {@code previous} to {@code next}. */
    public static void onRebind(TickingBlockEntity wrapper, TickingBlockEntity previous, TickingBlockEntity next) {
        BlockEntity nextEntity = TickerViews.boundBlockEntity(next);
        if (nextEntity == null || TickerViews.boundBlockEntity(previous) == nextEntity) {
            return; // unbound (removal: the wrapper is dead), or the same block entity (a state change such as lit)
        }
        BlockEntityStepper stepper = forLevel(nextEntity.getLevel());
        if (stepper != null) {
            stepper.joined.add(wrapper); // a different block entity took over this wrapper: it is new this tick
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Extra rounds

    /** The recheck before every extra step (unit W4a, requirement 7). Never loads a chunk. */
    private boolean stillEligible(Slot slot) {
        TickingBlockEntity ticker = slot.ticker;
        BlockEntity blockEntity = slot.blockEntity;
        if (!level.tickRateManager().runsNormally()
                || ticker.isRemoved()
                || TickerViews.blockEntityOf(ticker) != blockEntity
                || blockEntity.isRemoved()
                || blockEntity.getLevel() != level
                // The same check vanilla's loop uses before every call; it reads chunk tickets and loads nothing.
                || !level.shouldTickBlocksAt(blockEntity.getBlockPos())) {
            return false;
        }
        // Still the live wrapper registered for this position in its chunk (getChunkNow never loads a chunk).
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(BlockPos.getX(slot.pos)),
                SectionPos.blockToSectionCoord(BlockPos.getZ(slot.pos)));
        return chunk instanceof TickerViews.ChunkTickers tickers
                && tickers.localtime$tickersInLevel().get(blockEntity.getBlockPos()) == ticker;
    }

    /** One extra step: the live wrapper's own {@code tick()}, exactly as vanilla's loop calls it. */
    private void extraStep(Slot slot) {
        slot.taken++;
        Level savedLevel = contextLevel;
        long savedTime = contextTime;
        int savedRound = contextRound;
        int savedEarned = contextEarned;
        setContext(level, slot.clock.base() + slot.taken - 1, slot.taken, slot.earned);
        try {
            notifyObserver(slot.blockEntity);
            slot.ticker.tick();
        } finally {
            setContext(savedLevel, savedTime, savedRound, savedEarned);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Local time for the absolute-time adapters

    /**
     * The game time a block entity of {@code level} should see now: the local time of the planned step being taken,
     * or {@code vanilla} (the level's game time) outside one.
     */
    public static long localGameTime(Level level, long vanilla) {
        return level != null && level == contextLevel ? contextTime : vanilla;
    }

    /** Round (1-based) of the planned step being taken in {@code level}; 1 outside one. */
    public static int stepRound(Level level) {
        return level != null && level == contextLevel ? contextRound : 1;
    }

    /** Steps the target taking the current planned step earned in this tick; 1 outside one. */
    public static int stepsEarned(Level level) {
        return level != null && level == contextLevel ? contextEarned : 1;
    }

    private static void setContext(Level level, long time, int round, int earned) {
        contextLevel = level;
        contextTime = time;
        contextRound = round;
        contextEarned = earned;
    }

    private static void clearContext() {
        setContext(null, 0L, 1, 1);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests and diagnostics

    /**
     * Sets (or clears, with {@code null}) an observer called once per block-entity step in levels with a stepper,
     * right before the step: round one of every ticker vanilla calls and every extra step. For GameTests.
     */
    public static void setObserver(Consumer<BlockEntity> newObserver) {
        observer = newObserver;
    }

    private static void notifyObserver(BlockEntity blockEntity) {
        Consumer<BlockEntity> o = observer;
        if (o != null) {
            o.accept(blockEntity);
        }
    }

    /** The phase (0 to 3) of the ticker at {@code pos} in {@code level}: 0 when it has no clock. For tests. */
    public static int phaseAt(ServerLevel level, BlockPos pos) {
        Slot slot = slotAt(level, pos);
        return slot == null ? 0 : slot.clock.phase();
    }

    /** Whether the ticker at {@code pos} in {@code level} currently has a clock. For tests and diagnostics. */
    public static boolean hasClockAt(ServerLevel level, BlockPos pos) {
        return slotAt(level, pos) != null;
    }

    /** Number of tickers with a clock in {@code level}. For tests and diagnostics. */
    public static int clockCount(ServerLevel level) {
        BlockEntityStepper stepper = forLevel(level);
        return stepper == null ? 0 : stepper.slots.size();
    }

    private static Slot slotAt(ServerLevel level, BlockPos pos) {
        BlockEntityStepper stepper = forLevel(level);
        if (stepper == null) {
            return null;
        }
        long packed = pos.asLong();
        for (Slot slot : stepper.slots.values()) {
            if (slot.pos == packed) {
                return slot;
            }
        }
        return null;
    }

    /** One ticker inside a field: its live wrapper, the block entity and position it was planned for, its clock. */
    static final class Slot {
        final TickingBlockEntity ticker;
        final BlockEntity blockEntity;
        final long pos;
        final TickerClock clock = new TickerClock();
        /** Steps earned this tick and steps taken so far (the round of the last step). */
        int earned;
        int taken;

        Slot(TickingBlockEntity ticker, BlockEntity blockEntity, long pos) {
            this.ticker = ticker;
            this.blockEntity = blockEntity;
            this.pos = pos;
        }

        @Override
        public String toString() {
            return "Slot[" + blockEntity + " @ " + BlockPos.of(pos) + ", " + clock + "]";
        }
    }
}
