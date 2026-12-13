package localtime.step.block;

import java.util.function.Consumer;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.FieldClocks;
import localtime.step.LevelStepper;
import localtime.step.RoundScheduler;
import localtime.step.StepLevel;
import localtime.time.BlockOwnTime;
import localtime.time.HopperClock;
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
 * {@code TickingBlockEntity} a mod may add directly is left to vanilla: one ordinary call per tick, no clock. Every
 * block entity is a target; none is exempt (trial spawners and vaults were, under D32, until unit W4e).
 *
 * <p><b>Own time of trial spawners and vaults (unit W4e).</b> They keep deadlines as absolute times, saved with the
 * block and partly written outside their ticker, so instead of a step context they keep a persistent own-time offset
 * ({@link BlockOwnTime}): before every extra step of such a block entity that follows a call it already took this tick the
 * offset grows by one ({@link TickerSlots#extraStep}), and on a tick a slow field withholds vanilla's call it shrinks by one
 * ({@link #roundOne}). Their reads of the game time, inside and outside the ticker, see own time, which therefore
 * advances by one per ticker call at every rate. Only these two classes are affected; every other block entity pays
 * one {@code instanceof} per call decision.
 *
 * <p><b>Round one is vanilla's call.</b> {@code LevelMixin} conditions vanilla's own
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
 * wrapper is removed (block broken or replaced, chunk unloaded) or rebound to another block entity or once no field in
 * this tick's index covers their position (even if vanilla does not visit the ticker), and dropped with this object
 * when the level's index becomes empty.
 *
 * <p><b>Field clocks.</b> Each field (by owner) also has a phase of its own ({@link FieldClocks}), advanced by the
 * field's rate once per level tick in {@link #begin} while the level runs normally, kept across rate changes and
 * dropped when the owner no longer has a field in this level's index. A ticker's clock is created (its first planned
 * tick in a field) at the governing field's phase from before this tick's advance, so at a fractional rate every
 * ticker of one field steps on the same outer ticks however far apart they were placed; hoppers in a loop then see
 * vanilla's cooldown order (finding F1). After that the phase is the ticker's own: a ticker whose governing field
 * changes (another owner's field becomes nearest) keeps it, and a ticker that misses ticks its field does not (its
 * chunk is not block-ticking, or see "Not really ticked" below) falls out of step with that field until its clock is
 * discarded.
 *
 * <p><b>Not really ticked.</b> A ticker whose chunk says it would not tick now ({@code LevelChunk.isTicking(pos)}:
 * outside the world border, or the chunk's entities are not loaded yet) gets vanilla's one call, which does nothing,
 * with no clock advance, no extra steps and no observer call, both in round one and in the recheck before every extra
 * step (finding F5). The other no-op inside vanilla's bound ticker, a block state that is not valid for the block
 * entity's type (vanilla logs it and skips the ticker), is not checked: such a ticker's clock still advances and its
 * extra steps are empty calls.
 *
 * <p><b>New tickers.</b> A wrapper added to the level ({@code Level.addBlockEntityTicker}) or rebound to a
 * different block entity during this tick takes one ordinary vanilla call this tick (if vanilla visits it); it is
 * planned from the next tick on. Unit W4c, rule S10: if its position's governing field earns two or more steps this
 * tick, it also takes a step in the {@code "lateBlockEntities"} group (right after this one) of every round from the
 * round it was created in (or the next, if that round's block-entity group had already started) up to the field's
 * steps, with a clock started at the field's phase ({@link LateTickers#candidate}). Without that a piston's moving block
 * would finish several local ticks after its redstone, and a sticky piston would leave its block behind.
 *
 * <p><b>Local time.</b> While a planned target takes a step, {@link BlockStepContext#localGameTime} answers that step's local time
 * ({@link TickerClock}); the absolute-time adapters (beacon, conduit, daylight detector) read it instead
 * of {@code Level.getGameTime()}, and the hopper adapter reads the step's round ({@link BlockStepContext#stepRound},
 * {@link BlockStepContext#stepsEarned}). The step context names the block entity being stepped, and every adapter passes the block
 * entity it is working for: only that same block entity sees the local values. Anything else ticked or touched from
 * inside the step (for example another mod's accelerator calling a neighbour's ticker directly) sees vanilla's value
 * (finding F2). Outside a planned step every adapter sees vanilla's value. {@code Level.getGameTime} itself is never
 * changed. Modded block entities that keep a private clock (a network manager, wall-clock time) are out of scope:
 * they step at their local rate but read their own clocks unchanged.
 *
 * <p><b>Other mods: an interaction that was not checked against a real mod</b> (finding F6).
 * <ul>
 * <li>Another mod's condition or redirect on the same {@code ticker.tick()} call in {@code Level.tickBlockEntities}
 * (for example a lag limiter) can skip vanilla's call after {@link #roundOne} has already advanced the ticker's clock
 * and queued its extra steps; the extra steps then still run, so the clock advances on a tick where vanilla did not
 * tick the block entity.</li>
 * </ul>
 *
 * <p><b>Sleeping block entities (Lithium 0.15.4, checked against its bytecode).</b> Lithium puts idle furnaces,
 * hoppers, brewing stands, campfires, crafters and shulker boxes to sleep by rebinding the chunk's wrapper to a
 * stand-in ticker ({@code SleepingBlockEntity}: a no-op ticker whose position is {@code null}, which its own wrap of
 * {@code shouldTickBlocksAt} in {@code tickBlockEntities} filters out, so vanilla never calls it; and
 * {@code SleepUntilTimeBlockEntityTickInvoker}, which rebinds back and ticks the block entity once the game time
 * reaches the next tick). While asleep {@link TickerViews#blockEntityOf} answers {@code null}: the block entity takes
 * no steps (it is idle; a sleeping hopper is never on cooldown), and its clock is swept at the next tick's start.
 * Waking (a rebind from the stand-in back to the block entity the wrapper last had, see
 * {@link TickerViews.Wrapper#localtime$lastBlockEntity}) is handled so the block entity follows its field from the
 * wake on:
 * <ul>
 * <li>Woken between ticks (a player's action): nothing special; it is planned from the next tick with a clock at the
 * field's phase, like any ticker entering a field.</li>
 * <li>Woken during the tick: it joins like a new ticker, except that on a tick its slow field does not step it takes
 * no call ({@link #roundOne}), and woken during extra round {@code r} it steps from round {@code r} (in the late
 * group), not {@code r + 1}. Woken during round one after vanilla's loop has passed its position, it takes rounds 2
 * and up only (one step short at a fast rate; such a ticker cannot be told from one not yet visited).</li>
 * <li>Put to sleep after a step and woken later in the same tick: the new plan replaces the old one, which is retired
 * and takes no further step, and the new plan starts after the last round the block entity already took this tick.
 * A wrapper has at most one live plan in a tick, and a block entity takes at most its field's steps in a tick, at
 * most one per round.</li>
 * <li>A stand-in ticker in a field that earns no step this tick is not called ({@link #standInWaits}), so Lithium's
 * "sleep until the next tick" wakes on the field's next step, not on the next game tick.</li>
 * <li>Lithium marks a sleeping hopper's {@code tickedGameTime} as {@code Long.MAX_VALUE}; the hopper cooldown keys
 * treat it as a mark, not a time ({@link HopperClock#marked}).</li>
 * </ul>
 * The same holds for any mod that rebinds wrappers to stand-in tickers in the same way; none other was checked.
 *
 * <p><b>Cost.</b> With no field in the level there is no stepper and none of this runs. With a field: per level tick,
 * one hash lookup per field for the field clocks and one index lookup per clock for the sweep; per ticker that a field
 * covers, one chunk lookup
 * ({@code getChunkNow}, which loads nothing) and vanilla's {@code isTicking} (a world-border test, the chunk's full
 * status and one hash lookup of the chunk's entity status); per extra step, one {@code isTicking} more (the chunk is already looked up there).
 * A ticker outside every field, in a level that has a field, still pays on each vanilla call: unwrapping the ticker,
 * the "joined this tick" lookup and one spatial query that misses. It pays none of the chunk checks above. Not
 * measured; a machine room far from the field is a case to profile in W5.
 *
 * <p>Server thread only.
 */
public final class BlockEntityStepper {
    /** Test and diagnostics hook, called once per block-entity step of a level with a stepper. Normally null. */
    private static Consumer<BlockEntity> observer;

    private final ServerLevel level;
    private final RoundScheduler scheduler;
    /** The planned tickers and the block-entity group (rounds 2 and up). */
    private final TickerSlots slots;
    /** Unit W4c, S10: tickers created during the tick, in the group right after the block-entity group. */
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
            LevelStepper stepper = access.localtime$stepper();
            return stepper == null ? null : stepper.blockEntities();
        }
        return null;
    }

    /** Unit W4b: steps {@code field} earns this tick by its field clock ({@link FieldClocks#steps}). */
    public int fieldSteps(Field field) {
        return fieldClocks.steps(field);
    }

    /** Unit W4c, S11: the clocks of this level's fields. */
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
            // loaded): its one call goes ahead, with no clock advance, no extra steps and no new clock (F5).
            return true;
        }
        return slots.roundOne(ticker, blockEntity, pos, field);
    }

    /**
     * Whether vanilla's call to {@code ticker}, a live wrapper bound to another mod's stand-in ticker (not a vanilla
     * bound ticker), is withheld this tick: its position is in a field that earns no step this tick and its chunk
     * would tick it. Lithium's "sleep until the next tick" ticker is such a stand-in; it wakes the block entity and
     * ticks it in the same call, which would be a step the slow field did not grant. On a tick the field steps (or
     * outside every field) the stand-in gets vanilla's one call. No block entity is exempt from fields any more: trial
     * spawners and vaults, exempt under D32 until unit W4e, follow the field on their own time ({@link BlockOwnTime}).
     * Lithium does not put them to sleep; a stand-in withheld for one would change no offset (only real calls and
     * calls a field withholds from the block entity itself do).
     */
    private boolean standInWaits(TickingBlockEntity ticker) {
        BlockPos pos = ticker.getPos();
        if (pos == null) {
            return false;
        }
        return stepsAt(pos) == 0 && isTickingNow(pos);
    }

    /** Called at the head of {@code Level.tickBlockEntities}: round one's block-entity group starts (S10). */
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
     * a ticker that is not a vanilla bound ticker (another mod's stand-in, such as Lithium's sleeping ticker) back to
     * the block entity the wrapper had before is a wake ({@link LateTickers#candidate}, {@link #roundOne}); a rebind to
     * a different block entity makes the wrapper new this tick.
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
     * Steps the position of {@code blockEntity} earns in the current tick of its level: its governing field's steps
     * ({@link FieldClocks#steps}), or 1 if no field covers it or the level has no stepper.
     * For the hopper cooldown adapters ({@link HopperClock#markedDestinationKey}). Never loads a chunk.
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

    /** Called by {@link LevelStepper#runExtraRounds()} after the last round: tickers added from now on wait (S10). */
    public void endTick() {
        late.endTick();
    }

    /** S10: steps late tickers took in extra rounds in {@code level}'s current (or last) tick. For tests. */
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
        return chunk instanceof TickerViews.ChunkTickers tickers && tickers.localtime$isTicking(pos);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Local time for the absolute-time adapters ({@link BlockStepContext}); kept here for tests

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
