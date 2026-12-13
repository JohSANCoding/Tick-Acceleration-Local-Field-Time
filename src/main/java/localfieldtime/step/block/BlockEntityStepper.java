package localfieldtime.step.block;

import java.util.function.Consumer;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.step.FieldClocks;
import localfieldtime.step.LevelStepper;
import localfieldtime.step.RoundScheduler;
import localfieldtime.step.StepLevel;
import localfieldtime.time.BlockOwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
/**
 * Steps the block entities of one level: decides in round one whether vanilla's own {@code ticker.tick()} call runs,
 * and gives each chunk's live ticker wrapper with two or more steps its slots in the block-entity group, where every
 * extra step calls the same wrapper. Each ticker has a {@link TickerClock}, started at its field's phase; tickers
 * created or woken during a tick join the late group. Owned by {@link LevelStepper}; server thread only.
 */
public final class BlockEntityStepper {
    /** Test and diagnostics hook, called once per block-entity step of a level with a stepper. Normally null. */
    private static Consumer<BlockEntity> observer;

    private final ServerLevel level;
    private final RoundScheduler scheduler;
    /** The planned tickers and the block-entity group (rounds 2 and up). */
    private final TickerSlots slots;
    /** Tickers created during the tick, in the group right after the block-entity group. */
    private final LateTickers late;
    /** Wrappers added, rebound or woken during this tick. */
    private final TickerJoins joins = new TickerJoins();
    /** The phase of each field of this level, by owner. Never saved. */
    private final FieldClocks fieldClocks = new FieldClocks();
    private FieldIndex index = FieldIndex.EMPTY;

    public BlockEntityStepper(ServerLevel level, RoundScheduler scheduler) {
        this.level = level;
        this.scheduler = scheduler;
        this.slots = new TickerSlots(level, scheduler, fieldClocks);
        this.late = new LateTickers(level, scheduler, slots, fieldClocks);
    }

    /** The block-entity stepper of {@code level}, or {@code null} if it is not a server level with a stepper. */
    public static BlockEntityStepper forLevel(Level level) {
        if (level instanceof StepLevel access) {
            LevelStepper stepper = access.localfieldtime$stepper();
            return stepper == null ? null : stepper.blockEntities();
        }
        return null;
    }

    /** Steps {@code field} earns this tick by its field clock. */
    public int fieldSteps(Field field) {
        return fieldClocks.steps(field);
    }

    public FieldClocks fieldClocks() {
        return fieldClocks;
    }

    /** Starts this level's tick with its new index. Called from {@link LevelStepper}'s own begin. */
    public void begin(FieldIndex index) {
        this.index = index;
        slots.nextTick();
        joins.clear();
        BlockStepContext.clearContext();
        // Field clocks advance once per level tick while the level runs normally (a frozen tick advances nothing).
        boolean running = level.tickRateManager().runsNormally();
        fieldClocks.tick(index.fields(), running);
        slots.resetGroupRound();
        late.begin(index, running);
        // Release the clocks of tickers that are gone: removed, replaced, unloaded or rebound to another block entity.
        slots.sweep(index);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Hooks called by the mixins

    /**
     * Round one, called in place of vanilla's {@code ticker.tick()} call decision: returns whether vanilla makes the
     * call. Vanilla has already checked removal, the tick-rate manager and {@code shouldTickBlocksAt}.
     */
    public boolean roundOne(TickingBlockEntity ticker) {
        if (BlockStepContext.contextBlockEntity != null) {
            BlockStepContext.clearContext();
        }
        if (scheduler.isRunning()) {
            return true; // never plan from inside a step; vanilla's call goes ahead untouched
        }
        BlockEntity blockEntity = TickerViews.blockEntityOf(ticker);
        if (blockEntity == null) {
            // Not a chunk's live wrapper, or a wrapper bound to another mod's stand-in ticker: vanilla, no clock; a
            // stand-in in a slow field waits for a tick on which the field steps.
            return !(ticker instanceof TickerViews.Wrapper) || !standInWaits(ticker);
        }
        if (joins.joined(ticker)) {
            if (joins.woken(ticker) && stepsAt(ticker.getPos()) == 0 && isTickingNow(ticker.getPos())) {
                BlockOwnTime.withheld(blockEntity, level);
                return false; // woken on a tick its slow field does not step: no step, planned from the next tick
            }
            BlockOwnTime.vanillaCall(blockEntity, level.getGameTime());
            notifyObserver(blockEntity);
            return true; // new (or woken) this tick: one ordinary call, clock untouched, planned from the next tick
        }
        BlockPos pos = ticker.getPos();
        Field field = index.resolve(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (field == null) {
            slots.discard(ticker); // final exit: discard the clock; never feed normal speed into it
            BlockOwnTime.vanillaCall(blockEntity, level.getGameTime());
            notifyObserver(blockEntity);
            return true;
        }
        if (!isTickingNow(pos)) {
            // Vanilla's bound ticker would do nothing (outside the world border, or the chunk's entities are not
            // loaded): its one call goes ahead, with no clock advance, no extra steps and no new clock.
            return true;
        }
        return slots.roundOne(ticker, blockEntity, pos, field);
    }

    /**
     * Whether vanilla's call to a wrapper bound to another mod's stand-in ticker is withheld: its field earns no step
     * this tick. Lithium's "sleep until the next tick" stand-in wakes and ticks the block entity in one call, which
     * would be a step the slow field did not grant; withheld, it wakes on the field's next step.
     */
    private boolean standInWaits(TickingBlockEntity ticker) {
        BlockPos pos = ticker.getPos();
        if (pos == null) {
            return false;
        }
        return stepsAt(pos) == 0 && isTickingNow(pos);
    }

    /** Called at the head of {@code Level.tickBlockEntities}: round one's block-entity group starts. */
    public void beginRoundOne() {
        slots.beginRoundOne();
    }

    /** Called at the end of {@code Level.tickBlockEntities}. */
    public void endRoundOne() {
        BlockStepContext.clearContext();
    }

    /** Called when vanilla adds {@code ticker} to {@code level}'s ticker list. */
    public static void onTickerAdded(Level level, TickingBlockEntity ticker) {
        BlockEntityStepper stepper = forLevel(level);
        if (stepper != null) {
            stepper.joins.join(ticker);
            stepper.late.candidate(ticker, TickerViews.blockEntityOf(ticker), false, stepper.index);
        }
    }

    /**
     * Called when a chunk's live wrapper is about to be rebound from {@code previous} to {@code next}. A rebind from
     * another mod's stand-in (such as Lithium's sleeping ticker) back to the wrapper's last block entity is a wake; a
     * rebind to a different block entity makes the wrapper new this tick.
     */
    public static void onRebind(TickingBlockEntity wrapper, TickingBlockEntity previous, TickingBlockEntity next) {
        BlockEntity previousEntity = TickerViews.boundBlockEntity(previous);
        BlockEntity nextEntity = TickerViews.boundBlockEntity(next);
        boolean wake = TickerJoins.rebindIsWake(wrapper, previousEntity, nextEntity);
        if (nextEntity == null || previousEntity == nextEntity) {
            return; // unbound (removal or a stand-in), or the same block entity (a state change such as lit)
        }
        BlockEntityStepper stepper = forLevel(nextEntity.getLevel());
        if (stepper != null) {
            stepper.joins.join(wrapper); // it has no plan for this tick: vanilla's one call, or none (a wake)
            if (wake) {
                stepper.joins.wake(wrapper);
            }
            stepper.late.candidate(wrapper, nextEntity, wake, stepper.index);
        }
    }

    /**
     * Steps the position of {@code blockEntity} earns this tick: its governing field's steps, or 1 outside every field
     * or without a stepper. For the hopper cooldown adapters. Never loads a chunk.
     */
    public static int stepsThisTick(BlockEntity blockEntity) {
        Level level = blockEntity.getLevel();
        BlockEntityStepper stepper = level == null ? null : forLevel(level);
        if (stepper == null) {
            return 1;
        }
        return stepper.stepsAt(blockEntity.getBlockPos());
    }

    /** As {@link #stepsThisTick(BlockEntity)} for a block position of {@code level}. For tests and diagnostics. */
    public static int stepsThisTick(ServerLevel level, BlockPos pos) {
        BlockEntityStepper stepper = forLevel(level);
        return stepper == null ? 1 : stepper.stepsAt(pos);
    }

    private int stepsAt(BlockPos pos) {
        Field field = index.resolve(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return field == null ? 1 : fieldClocks.steps(field);
    }

    /** Called by {@link LevelStepper#runExtraRounds()} after the last round: tickers added from now on wait. */
    public void endTick() {
        late.endTick();
    }

    /** Steps late tickers took in extra rounds in {@code level}'s current (or last) tick. For tests. */
    public static int lateSteps(ServerLevel level) {
        BlockEntityStepper stepper = forLevel(level);
        return stepper == null ? 0 : stepper.late.lateSteps();
    }

    /**
     * Whether the chunk holding {@code pos} would really tick a block entity there now: vanilla's
     * {@code LevelChunk.isTicking(pos)}, which the bound ticker checks before calling the block entity's ticker. Never
     * loads a chunk; a chunk that is not loaded as a full chunk counts as not ticking.
     */
    private boolean isTickingNow(BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk instanceof TickerViews.ChunkTickers tickers && tickers.localfieldtime$isTicking(pos);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Local time for the absolute-time adapters (BlockStepContext); kept here for tests

    /** As {@link BlockStepContext#localGameTime}. */
    public static long localGameTime(BlockEntity blockEntity, long vanilla) {
        return BlockStepContext.localGameTime(blockEntity, vanilla);
    }

    /** As {@link BlockStepContext#stepRound}. */
    public static int stepRound(BlockEntity blockEntity) {
        return BlockStepContext.stepRound(blockEntity);
    }

    /** As {@link BlockStepContext#stepsEarned}. */
    public static int stepsEarned(BlockEntity blockEntity) {
        return BlockStepContext.stepsEarned(blockEntity);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests and diagnostics

    /**
     * Sets (or clears, with {@code null}) an observer called once per block-entity step in levels with a stepper,
     * right before the step: round one of every ticker vanilla calls (except a ticker inside a field whose chunk would
     * not tick it, whose vanilla call does nothing) and every extra step. For GameTests.
     */
    public static void setObserver(Consumer<BlockEntity> newObserver) {
        observer = newObserver;
    }

    static void notifyObserver(BlockEntity blockEntity) {
        Consumer<BlockEntity> o = observer;
        if (o != null) {
            o.accept(blockEntity);
        }
    }

    /** The phase (0 to 3) of the ticker at {@code pos} in {@code level}: 0 when it has no clock. For tests. */
    public static int phaseAt(ServerLevel level, BlockPos pos) {
        TickerSlots.Slot slot = slotAt(level, pos);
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

    private static TickerSlots.Slot slotAt(ServerLevel level, BlockPos pos) {
        BlockEntityStepper stepper = forLevel(level);
        if (stepper == null) {
            return null;
        }
        return stepper.slots.slotAt(pos);
    }
}
