package localtime.step;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.ArrayList;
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
 * {@code TickingBlockEntity} a mod may add directly is left to vanilla: one ordinary call per tick, no clock. Every
 * block entity is a target; none is exempt (trial spawners and vaults were, under D32, until unit W4e).
 *
 * <p><b>Own time of trial spawners and vaults (unit W4e).</b> They keep deadlines as absolute times, saved with the
 * block and partly written outside their ticker, so instead of a step context they keep a persistent own-time offset
 * ({@link BlockOwnTime}): before every extra step of such a block entity that follows a call it already took this tick the
 * offset grows by one ({@link #extraStep}), and on a tick a slow field withholds vanilla's call it shrinks by one
 * ({@link #roundOne}). Their reads of the game time, inside and outside the ticker, see own time, which therefore
 * advances by one per ticker call at every rate. Only these two classes are affected; every other block entity pays
 * one {@code instanceof} per call decision.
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
 * steps, with a clock started at the field's phase ({@link #lateCandidate}). Without that a piston's moving block
 * would finish several local ticks after its redstone, and a sticky piston would leave its block behind.
 *
 * <p><b>Local time.</b> While a planned target takes a step, {@link #localGameTime} answers that step's local time
 * ({@link TickerClock}); the absolute-time adapters (beacon, conduit, daylight detector) read it instead
 * of {@code Level.getGameTime()}, and the hopper adapter reads the step's round ({@link #stepRound},
 * {@link #stepsEarned}). The step context names the block entity being stepped, and every adapter passes the block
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
    // The step being taken right now, for the absolute-time adapters: the block entity being stepped and its local
    // values. Set only for the duration of one planned step.
    private static BlockEntity contextBlockEntity;
    private static long contextTime;
    private static int contextRound = 1;
    private static int contextEarned = 1;
    /** Test and diagnostics hook, called once per block-entity step of a level with a stepper. Normally null. */
    private static Consumer<BlockEntity> observer;

    /** Unit W4c, S10: the late-ticker group's one driver target per tick. */
    private static final Object LATE_DRIVER = new Object() {
        @Override
        public String toString() {
            return "lateBlockEntitiesDriver";
        }
    };

    private final ServerLevel level;
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<Slot> group;
    /** Unit W4c, S10: the group right after {@link #group} that steps tickers created during the tick. */
    private final RoundScheduler.Group<Object> lateGroup;
    /** S10: tickers added or rebound during this tick at a position whose field earns two or more steps. */
    private final ArrayList<Late> late = new ArrayList<>();
    /** S10: whether tickers added now can be late tickers (from {@link #begin} to {@link #endTick}, while running). */
    private boolean lateOpen;
    /** S10: the highest round whose block-entity group has started this tick (1: vanilla's own phase); 0 if none. */
    private int groupRoundStarted;
    /** S10: steps taken by late tickers in extra rounds this tick; for tests and diagnostics. */
    private int lateSteps;
    /** Clock of each ticker inside a field, by live wrapper. Never saved. */
    private final Reference2ObjectOpenHashMap<TickingBlockEntity, Slot> slots = new Reference2ObjectOpenHashMap<>();
    /** Wrappers added or rebound to another block entity during this tick. Cleared every tick. */
    private final ReferenceOpenHashSet<TickingBlockEntity> joined = new ReferenceOpenHashSet<>();
    /** Wrappers of {@link #joined} that are a block entity waking up from another mod's stand-in ticker. */
    private final ReferenceOpenHashSet<TickingBlockEntity> woken = new ReferenceOpenHashSet<>();
    /** The phase of each field of this level, by owner. Never saved. */
    private final FieldClocks fieldClocks = new FieldClocks();
    private FieldIndex index = FieldIndex.EMPTY;
    /** Counts this stepper's ticks ({@link #begin}): tells a slot's step record of this tick from an older one. */
    private int tickSerial;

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
        this.lateGroup = scheduler.addGroup("lateBlockEntities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Object target) {
                return true;
            }

            @Override
            public void step(Object target) {
                stepLate(scheduler.currentRound());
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

    /** Unit W4b: steps {@code field} earns this tick by its field clock ({@link FieldClocks#steps}). */
    int fieldSteps(Field field) {
        return fieldClocks.steps(field);
    }

    /** Unit W4c, S11: the clocks of this level's fields. */
    FieldClocks fieldClocks() {
        return fieldClocks;
    }

    /** Starts this level's tick with its new index. Called from {@link LevelStepper}'s own begin. */
    void begin(FieldIndex index) {
        this.index = index;
        tickSerial++;
        joined.clear();
        woken.clear();
        clearContext();
        // Field clocks advance once per level tick while the level runs normally (a frozen tick advances nothing).
        boolean running = level.tickRateManager().runsNormally();
        fieldClocks.tick(index.fields(), running);
        // W4c, S10: a driver for tickers created during this tick, when some field earns two or more steps.
        late.clear();
        lateSteps = 0;
        groupRoundStarted = 0;
        int maxSteps = 0;
        if (running) {
            for (Field f : index.fields()) {
                maxSteps = Math.max(maxSteps, fieldClocks.steps(f));
            }
        }
        lateOpen = maxSteps >= 2;
        if (lateOpen) {
            lateGroup.add(LATE_DRIVER, maxSteps);
        }
        // Release the clocks of tickers that are gone: removed, replaced, unloaded or rebound to another block entity.
        ObjectIterator<Reference2ObjectMap.Entry<TickingBlockEntity, Slot>> it = slots.reference2ObjectEntrySet()
                .fastIterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (slot.ticker.isRemoved() || TickerViews.blockEntityOf(slot.ticker) != slot.blockEntity
                    // No field covers it any more: a final exit even if vanilla does not visit it (chunk not ticking).
                    || index.resolveBlock(BlockPos.getX(slot.pos), BlockPos.getY(slot.pos), BlockPos.getZ(slot.pos))
                            == null) {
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
        if (contextBlockEntity != null) {
            clearContext();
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
        if (joined.contains(ticker)) {
            if (woken.contains(ticker) && stepsAt(ticker.getPos()) == 0 && isTickingNow(ticker.getPos())) {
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
            if (!slots.isEmpty()) {
                slots.remove(ticker); // final exit: discard the clock; never feed normal speed into it
            }
            BlockOwnTime.vanillaCall(blockEntity, level.getGameTime());
            notifyObserver(blockEntity);
            return true;
        }
        if (!isTickingNow(pos)) {
            // Vanilla's bound ticker would do nothing (outside the world border, or the chunk's entities are not
            // loaded): its one call goes ahead, with no clock advance, no extra steps and no new clock (F5).
            return true;
        }
        long packed = pos.asLong();
        Slot slot = slots.get(ticker);
        if (slot == null || slot.blockEntity != blockEntity || slot.pos != packed) {
            // A new clock starts in phase with its governing field, as the field was before this tick's advance (F1).
            slot = new Slot(ticker, blockEntity, packed, fieldClocks.phaseBefore(field.owner()));
            Slot previous = slots.put(ticker, slot);
            if (previous != null) {
                previous.retired = true;
            }
        }
        int steps = slot.clock.advance(field.rateQuarters(), level.getGameTime());
        if (steps == 0) {
            BlockOwnTime.withheld(blockEntity, level); // W4e, T2: own time stands still on a tick without a call
            return false; // slow field, no step earned this tick: not ticked at all
        }
        slot.earned = steps;
        slot.taken = 1;
        slot.steppedTick = tickSerial;
        slot.steppedRound = 1;
        BlockOwnTime.vanillaCall(blockEntity, level.getGameTime());
        setContext(blockEntity, slot.clock.base(), 1, steps);
        notifyObserver(blockEntity);
        if (steps >= 2) {
            group.add(slot, steps);
        }
        return true;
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
        if (!scheduler.isRunning()) {
            groupRoundStarted = Math.max(groupRoundStarted, 1);
        }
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
            stepper.lateCandidate(ticker, TickerViews.blockEntityOf(ticker), false);
        }
    }

    /**
     * Called when a chunk's live wrapper is about to be rebound from {@code previous} to {@code next}. A rebind from
     * a ticker that is not a vanilla bound ticker (another mod's stand-in, such as Lithium's sleeping ticker) back to
     * the block entity the wrapper had before is a wake ({@link #lateCandidate}, {@link #roundOne}); a rebind to a
     * different block entity makes the wrapper new this tick.
     */
    public static void onRebind(TickingBlockEntity wrapper, TickingBlockEntity previous, TickingBlockEntity next) {
        BlockEntity previousEntity = TickerViews.boundBlockEntity(previous);
        BlockEntity nextEntity = TickerViews.boundBlockEntity(next);
        boolean wake = false;
        if (wrapper instanceof TickerViews.Wrapper view) {
            if (nextEntity == null) {
                if (previousEntity != null) {
                    // Bound to a stand-in: remember the block entity (kept from one stand-in to the next).
                    view.localtime$setLastBlockEntity(previousEntity);
                }
            } else {
                wake = previousEntity == null && view.localtime$lastBlockEntity() == nextEntity;
                view.localtime$setLastBlockEntity(null); // bound again: hold no replaced block entity
            }
        }
        if (nextEntity == null || previousEntity == nextEntity) {
            return; // unbound (removal or a stand-in), or the same block entity (a state change such as lit)
        }
        BlockEntityStepper stepper = forLevel(nextEntity.getLevel());
        if (stepper != null) {
            stepper.joined.add(wrapper); // it has no plan for this tick: vanilla's one call, or none (a wake)
            if (wake) {
                stepper.woken.add(wrapper);
            }
            stepper.lateCandidate(wrapper, nextEntity, wake);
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
    void endTick() {
        lateOpen = false;
        late.clear();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Unit W4c, S10: tickers created during the tick do not wait

    /**
     * S10: a ticker added or rebound during round {@code r} of this tick, at a position whose governing field earns
     * {@code N >= 2} steps, steps in the late group of every round from its first round
     * ({@link ScheduledTickRule#lateFirstRound}) to {@code N}; in round one its step is vanilla's own call (if vanilla
     * visits it: a ticker added during vanilla's block-entity phase waits in vanilla's pending list). Its clock starts
     * now at the field's phase before this tick's advance, so it ends the tick in phase with the field and is planned
     * as an ordinary ticker from the next tick on. This replaces "new tickers wait" for such positions.
     */
    private void lateCandidate(TickingBlockEntity ticker, BlockEntity blockEntity, boolean wake) {
        if (!lateOpen || blockEntity == null || blockEntity.getLevel() != level) {
            return;
        }
        BlockPos pos = blockEntity.getBlockPos();
        Field field = index.resolve(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (field == null) {
            return;
        }
        int n = fieldClocks.steps(field);
        if (n < 2) {
            return;
        }
        int round = scheduler.isRunning() ? scheduler.currentRound() : 1;
        // A woken ticker is an existing member of vanilla's list that took no step while asleep: in an extra round it
        // also takes this round's step, in the late group after the block-entity group (a new ticker waits a round).
        int first = wake && round >= 2 ? round : ScheduledTickRule.lateFirstRound(round, groupRoundStarted >= round);
        // The same block entity may already have stepped this tick under its previous plan (it went to sleep after a
        // step and was woken later in the tick): never again in a round it has taken.
        Slot previous = slots.get(ticker);
        boolean steppedThisTick = previous != null && previous.blockEntity == blockEntity
                && previous.steppedTick == tickSerial;
        if (steppedThisTick) {
            first = Math.max(first, previous.steppedRound + 1);
        }
        if (first > n) {
            return; // nothing left this tick; planned as usual from the next tick
        }
        Slot slot = new Slot(ticker, blockEntity, pos.asLong(), fieldClocks.phaseBefore(field.owner()));
        slot.clock.advance(field.rateQuarters(), level.getGameTime());
        slot.earned = n;
        slot.taken = 1;
        if (steppedThisTick) {
            slot.steppedTick = tickSerial;
            slot.steppedRound = previous.steppedRound;
        }
        if (previous != null) {
            previous.retired = true; // one live plan per wrapper: the old one takes no further step
        }
        slots.put(ticker, slot);
        late.add(new Late(slot, first, n));
    }

    /** S10: the late group's step in extra round {@code round}. */
    private void stepLate(int round) {
        markGroupRound(round);
        for (int i = 0; i < late.size(); i++) { // tickers added now have a later first round and are skipped
            Late l = late.get(i);
            if (!ScheduledTickRule.lateSteps(round, l.first, l.n) || !stillEligible(l.slot)) {
                continue;
            }
            l.slot.taken = round - 1;
            lateSteps++;
            extraStep(l.slot);
        }
    }

    private void markGroupRound(int round) {
        if (round > groupRoundStarted) {
            groupRoundStarted = round;
        }
    }

    /** S10: steps late tickers took in extra rounds in {@code level}'s current (or last) tick. For tests. */
    public static int lateSteps(ServerLevel level) {
        BlockEntityStepper stepper = forLevel(level);
        return stepper == null ? 0 : stepper.lateSteps;
    }

    private record Late(Slot slot, int first, int n) {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Extra rounds

    /** The recheck before every extra step (unit W4a, requirement 7). Never loads a chunk. */
    private boolean stillEligible(Slot slot) {
        if (scheduler.isRunning()) {
            markGroupRound(scheduler.currentRound()); // S10: this round's block-entity group has started
        }
        if (slot.retired) {
            return false; // replaced by a newer plan for the same wrapper ({@link #lateCandidate})
        }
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
        // Still the live wrapper registered for this position in its chunk (getChunkNow never loads a chunk), and the
        // chunk would really tick it now (vanilla's LevelChunk.isTicking, the check inside the bound ticker; F5).
        BlockPos pos = blockEntity.getBlockPos();
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(BlockPos.getX(slot.pos)),
                SectionPos.blockToSectionCoord(BlockPos.getZ(slot.pos)));
        return chunk instanceof TickerViews.ChunkTickers tickers
                && tickers.localtime$tickersInLevel().get(pos) == ticker
                && tickers.localtime$isTicking(pos);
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

    /** One extra step: the live wrapper's own {@code tick()}, exactly as vanilla's loop calls it. */
    private void extraStep(Slot slot) {
        slot.taken++;
        slot.steppedTick = tickSerial;
        slot.steppedRound = scheduler.currentRound();
        BlockEntity savedBlockEntity = contextBlockEntity;
        long savedTime = contextTime;
        int savedRound = contextRound;
        int savedEarned = contextEarned;
        BlockOwnTime.extraCall(slot.blockEntity, level); // W4e, T2: one more call this tick, one more tick of own time
        setContext(slot.blockEntity, slot.clock.base() + slot.taken - 1, slot.taken, slot.earned);
        try {
            notifyObserver(slot.blockEntity);
            slot.ticker.tick();
        } finally {
            setContext(savedBlockEntity, savedTime, savedRound, savedEarned);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Local time for the absolute-time adapters

    /**
     * The game time {@code blockEntity} should see now: the local time of the planned step being taken if
     * {@code blockEntity} is the block entity taking it, otherwise {@code vanilla} (the level's game time).
     */
    public static long localGameTime(BlockEntity blockEntity, long vanilla) {
        return blockEntity != null && blockEntity == contextBlockEntity ? contextTime : vanilla;
    }

    /** Local time minus game time for {@code blockEntity}'s current step: 0 unless it is taking a planned step. */
    public static long localTimeOffset(Level level, BlockEntity blockEntity) {
        long game = level.getGameTime();
        return localGameTime(blockEntity, game) - game;
    }

    /** Round (1-based) of the planned step {@code blockEntity} is taking now; 1 if it is not taking one. */
    public static int stepRound(BlockEntity blockEntity) {
        return blockEntity != null && blockEntity == contextBlockEntity ? contextRound : 1;
    }

    /** Steps {@code blockEntity} earned in this tick, if it is taking a planned step now; 1 otherwise. */
    public static int stepsEarned(BlockEntity blockEntity) {
        return blockEntity != null && blockEntity == contextBlockEntity ? contextEarned : 1;
    }

    private static void setContext(BlockEntity blockEntity, long time, int round, int earned) {
        contextBlockEntity = blockEntity;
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
     * right before the step: round one of every ticker vanilla calls (except a ticker inside a field whose chunk would
     * not tick it, whose vanilla call does nothing) and every extra step. For GameTests.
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
        final TickerClock clock;
        /** Steps earned this tick and steps taken so far (the round of the last step). */
        int earned;
        int taken;
        /** The tick ({@link #tickSerial}) and round of the last step this block entity took under any of its plans. */
        int steppedTick;
        int steppedRound;
        /**
         * Replaced in {@link #slots} by a newer plan for the same wrapper (a wake after a sleep, or a rebind): takes no
         * further extra step, so a wrapper has at most one live plan in a tick.
         */
        boolean retired;

        Slot(TickingBlockEntity ticker, BlockEntity blockEntity, long pos, int startPhase) {
            this.ticker = ticker;
            this.blockEntity = blockEntity;
            this.pos = pos;
            this.clock = new TickerClock(startPhase);
        }

        @Override
        public String toString() {
            return "Slot[" + blockEntity + " @ " + BlockPos.of(pos) + ", " + clock + "]";
        }
    }
}
