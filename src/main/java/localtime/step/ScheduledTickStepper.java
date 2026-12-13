package localtime.step;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.function.BiConsumer;
import localtime.LocalTime;
import localtime.field.Field;
import localtime.field.FieldIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Unit W4c: scheduled block and fluid ticks inside fields (rules S1 to S5, S7 to S9 of {@code w4c-rules.md}). Owned by
 * the level's {@link LevelStepper}, so it exists exactly while the level's field index is non-empty; its two phase
 * groups ({@code "scheduledBlocks"}, {@code "scheduledFluids"}) are the scheduler's first, before random ticks.
 *
 * <p><b>The invariant.</b> Entries never leave vanilla's queues and carry only an ordinary absolute trigger. For an
 * entry at a position inside a field, {@code trigger - k} is its remaining delay in that field's local steps, where
 * {@code k} is the game time of this tick's scheduled-tick phase and {@code N(P)} the steps the field governing the
 * position earns this tick ({@link FieldIndex#resolveBlock}, {@link FieldClocks#steps}; 1 outside every field). The
 * arithmetic is in {@link ScheduledTickRule}. There is no side state: saving, unloading, {@code hasScheduledTick},
 * de-duplication, a field switching off and {@code clearArea} need nothing.
 *
 * <ul>
 * <li><b>S1, hold.</b> Once per tick, right before vanilla collects the block queue ({@code ServerLevelScheduledTickMixin}),
 * every entry of both queues in an eligible container at a position with {@code N(P) = 0} gets
 * {@code trigger := max(trigger, k) + 1}.</li>
 * <li><b>S2.</b> Vanilla's own collection is untouched.</li>
 * <li><b>S3, extra rounds.</b> While running, if some field earns two or more steps, each group gets one driver target
 * with the largest steps. In round {@code r} it removes from eligible containers every entry with {@code N(P) >= r} and
 * {@code trigger <= k + r - 1} (at most {@link ScheduledTickRule#ROUND_LIMIT} per queue, in vanilla's intra-tick order;
 * leftovers are put back), puts them into vanilla's own {@code toRunThisTick} and lets vanilla's
 * {@code runCollectedTicks} run them through {@code ServerLevel.tickBlock}/{@code tickFluid} (so
 * {@code willTickThisTick} answers as in vanilla's phase), with {@code handlingTick} true, then vanilla's
 * {@code cleanupAfterTick}.</li>
 * <li><b>S4.</b> While round {@code r >= 2} of this level runs (and this tick's driver was added), an entry scheduled
 * into this level's queues at {@code P} gets {@code min(r, N(P)) - 1} added to its trigger ({@code LevelTicksMixin}).
 * The hook is attached only to this level's two queues.</li>
 * <li><b>S5, rebase.</b> After the scheduler returns ({@link LevelStepper#runExtraRounds()}, in its {@code finally}),
 * only if this tick's driver was added: every entry in an eligible container at a position with {@code N(P) >= 2} has
 * its trigger decreased by {@code N(P) - 1}.</li>
 * <li><b>S7.</b> "Running" is read once, at the start of the tick; while not running nothing is held, pulled, shifted
 * or rebased.</li>
 * <li><b>S8.</b> With no field in the level there is no stepper: the S1 hook is a null check and no schedule hook is
 * attached to the queues ({@link #dispose}).</li>
 * </ul>
 *
 * <p><b>Rewriting a trigger</b> is {@code LevelChunkTicks.removeIf} of exactly the entries concerned, then
 * {@code LevelChunkTicks.schedule} of a new entry of the same type, position, priority and sub-tick order (never
 * through {@code LevelTicks.schedule}, which would apply S4), then vanilla's {@code nextTickForContainer} entry is set
 * to the container's new head (or removed when it is empty), as vanilla's {@code clearArea} does. Containers are looked
 * up through {@code allContainers} and {@code tickCheck} every time; no chunk is loaded and no container is kept across
 * calls.
 *
 * <p><b>Cost.</b> Per tick with a field: one pass over the fields for the chunk sets; per S1 / S5 / extra round, one
 * pass over the entries of the eligible containers in chunks touched by the fields concerned, with one
 * {@link FieldIndex#resolveBlock} per entry.
 *
 * <p><b>Known limits</b> (accepted, not handled):
 * <ul>
 * <li>Two overlapping fields at the same slow rate with opposite phases, where the nearest owner of a position
 * alternates every tick, can hold a pending tick there indefinitely or let it run at normal speed; a single change of
 * owner can lose or gain up to one step. The fractional phase is kept per field, not per pending entry.</li>
 * <li>When vanilla's per-tick cap on scheduled ticks is reached, the entries spilled into an extra round run in
 * vanilla's intra-tick order without regard to their deadlines, so a spilled entry can run after a higher-priority entry
 * that was due one tick later. The tie order of entries in one chunk is not kept across a save and reload (vanilla's
 * serialisation does not keep it either).</li>
 * <li>Redstone torch burnout counts toggles per field on that field's local step counter; a torch that changes owner
 * field, or whose field is switched off, starts a fresh count.</li>
 * <li>A command that copies scheduled ticks ({@code /clone}) while an extra round is running applies the S4 scheduling
 * shift to a trigger that is already shifted.</li>
 * <li>Block events (rule S6) queued at a position in a slow field on a tick where the field earns no step are run by
 * vanilla's drain in that tick, not at the field's next step. An event queued before the drain of a stepping tick (by
 * a scheduled tick, for example a repeater) is on time; one queued after a tick's drain (by an entity on a pressure
 * plate, a block entity, or a player's packet) runs at the next tick's drain, also when that tick earns no step. So a
 * piston powered by direct player input, or by a mob on a pressure plate, can start up to
 * {@code ceil(4 / rateQuarters) - 1} ticks early (3 at 1/4x, 1 at 1/2x and 3/4x), and the moving block it creates
 * takes one ordinary step on that tick. Pistons driven from scheduled ticks inside the field (repeaters, torches,
 * observers) are not affected. Holding such events across ticks was tried and removed: a held event can outlive the
 * block it was queued for (a piston broken and replaced with another facing) and is not saved.</li>
 * </ul>
 *
 * <p>Server thread only.
 */
public final class ScheduledTickStepper implements TickQueueView.ScheduleHook {
    private static final Object BLOCK_DRIVER = new Object() {
        @Override
        public String toString() {
            return "scheduledBlocksDriver";
        }
    };
    private static final Object FLUID_DRIVER = new Object() {
        @Override
        public String toString() {
            return "scheduledFluidsDriver";
        }
    };

    private final ServerLevel level;
    private final ScheduledTickLevel access;
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<Object> blocks;
    private final RoundScheduler.Group<Object> fluids;
    private final TickQueueView<Block> blockQueue;
    private final TickQueueView<Fluid> fluidQueue;
    private final BiConsumer<BlockPos, Block> blockTicker;
    private final BiConsumer<BlockPos, Fluid> fluidTicker;

    private FieldIndex index = FieldIndex.EMPTY;
    private BlockEntityStepper clocks;
    /** Whether the level runs normally this tick, read once at the start of the tick (S7). */
    private boolean running;
    /** Whether this tick's drivers were added (S3); gates S4 and S5. */
    private boolean driverAdded;
    /** The largest steps any field earns this tick. */
    private int maxSteps;
    /** Chunks touched by a field that earns zero steps this tick (S1). */
    private final LongOpenHashSet zeroChunks = new LongOpenHashSet();
    /** Chunks touched by a field that earns two or more steps this tick, with the largest such steps (S3, S5). */
    private final Long2IntOpenHashMap fastChunks = new Long2IntOpenHashMap();

    // Scratch, reused.
    private final List<ScheduledTick<?>> hits = new ArrayList<>();
    private final IntArrayList hitSteps = new IntArrayList();
    private final List<ScheduledTick<?>> leftovers = new ArrayList<>();
    /** S11: each field owner's redstone-torch toggles, in that field's local steps. Never saved. */
    private final HashMap<UUID, List<RedstoneTorchBlock.Toggle>> torchToggles = new HashMap<>();

    /** This tick's counts (reset when the next tick begins); for tests and diagnostics. */
    private int held;
    private int pulled;
    private int rebased;

    @SuppressWarnings("unchecked")
    ScheduledTickStepper(ServerLevel level, RoundScheduler scheduler) {
        this.level = level;
        this.access = (ScheduledTickLevel) level;
        this.scheduler = scheduler;
        this.blockQueue = (TickQueueView<Block>) (Object) level.getBlockTicks();
        this.fluidQueue = (TickQueueView<Fluid>) (Object) level.getFluidTicks();
        this.blockTicker = access::localtime$tickBlock;
        this.fluidTicker = access::localtime$tickFluid;
        this.blocks = scheduler.addGroup("scheduledBlocks", driverStepper(true));
        this.fluids = scheduler.addGroup("scheduledFluids", driverStepper(false));
        blockQueue.localtime$setScheduleHook(this);
        fluidQueue.localtime$setScheduleHook(this);
    }

    private RoundScheduler.Stepper<Object> driverStepper(boolean blockGroup) {
        return new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Object target) {
                return true;
            }

            @Override
            public void step(Object target) {
                if (blockGroup) {
                    pull(blockQueue, blockTicker);
                } else {
                    pull(fluidQueue, fluidTicker);
                }
            }
        };
    }

    /** The scheduled-tick stepper of {@code level}, or {@code null} while no field is active there. */
    public static ScheduledTickStepper forLevel(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
        return stepper == null ? null : stepper.scheduledTicks();
    }

    /** Detaches the schedule hook from both queues (S8). Called when the level's stepper is dropped. */
    void dispose() {
        blockQueue.localtime$setScheduleHook(null);
        fluidQueue.localtime$setScheduleHook(null);
        driverAdded = false;
    }

    /**
     * Starts this level's tick. Called from {@link LevelStepper}'s begin, after the scheduler was cleared and the field
     * clocks have advanced.
     */
    void begin(FieldIndex index, BlockEntityStepper clocks) {
        this.index = index;
        this.clocks = clocks;
        driverAdded = false;
        maxSteps = 0;
        held = 0;
        pulled = 0;
        rebased = 0;
        zeroChunks.clear();
        fastChunks.clear();
        if (!torchToggles.isEmpty()) {
            // S11: a field's local time restarts when its clock is dropped, so its torch list goes with it.
            torchToggles.keySet().removeIf(owner -> !clocks.fieldClocks().has(owner));
        }
        running = level.tickRateManager().runsNormally();
        if (!running) {
            return; // S7
        }
        List<Field> fields = index.fields();
        for (int i = 0, n = fields.size(); i < n; i++) {
            Field f = fields.get(i);
            int s = clocks.fieldSteps(f);
            maxSteps = Math.max(maxSteps, s);
            if (s == 0 || s >= 2) {
                addChunks(f, s);
            }
        }
        if (maxSteps >= 2) {
            blocks.add(BLOCK_DRIVER, maxSteps);
            fluids.add(FLUID_DRIVER, maxSteps);
            driverAdded = true;
        }
    }

    /** Records every chunk the field's sphere can reach (with the index's one-section margin). */
    private void addChunks(Field f, int steps) {
        double r = f.radius();
        int minX = SectionPos.blockToSectionCoord(Mth.floor(f.x() - r)) - 1;
        int maxX = SectionPos.blockToSectionCoord(Mth.floor(f.x() + r)) + 1;
        int minZ = SectionPos.blockToSectionCoord(Mth.floor(f.z() - r)) - 1;
        int maxZ = SectionPos.blockToSectionCoord(Mth.floor(f.z() + r)) + 1;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                long key = ChunkPos.asLong(x, z);
                if (steps == 0) {
                    zeroChunks.add(key);
                } else if (fastChunks.get(key) < steps) {
                    fastChunks.put(key, steps);
                }
            }
        }
    }

    /** Whether this tick's extra-round drivers were added (S3). */
    boolean driverAdded() {
        return driverAdded;
    }

    /** The largest steps any field earns this tick. */
    int maxSteps() {
        return maxSteps;
    }

    /** {@code N(P)}: steps of the field governing block {@code pos} this tick; 1 outside every field. */
    int stepsAt(BlockPos pos) {
        Field f = index.resolveBlock(pos.getX(), pos.getY(), pos.getZ());
        return f == null ? ScheduledTickRule.NOT_COVERED : clocks.fieldSteps(f);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // S1

    /** S1: called once per tick, right before vanilla collects the block queue (so before either queue). */
    public void holdSlowEntries() {
        if (!running || zeroChunks.isEmpty() || scheduler.isRunning()) {
            return;
        }
        long k = level.getGameTime();
        LongIterator it = zeroChunks.iterator();
        while (it.hasNext()) {
            long key = it.next();
            held += rewrite(blockQueue, key, true, k);
            held += rewrite(fluidQueue, key, true, k);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // S5

    /**
     * S5: called once by {@link LevelStepper#runExtraRounds()} after the scheduler has returned from the last round,
     * whether or not the rounds completed. Does nothing unless this tick's driver was added.
     */
    void rebase() {
        if (!driverAdded) {
            return;
        }
        driverAdded = false;
        long k = level.getGameTime();
        ObjectIterator<Long2IntMap.Entry> it = fastChunks.long2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            long key = it.next().getLongKey();
            rebased += rewrite(blockQueue, key, false, k);
            rebased += rewrite(fluidQueue, key, false, k);
        }
    }

    /**
     * Rewrites, in the eligible container of chunk {@code key}, every entry held by S1 ({@code hold}) or rebased by S5
     * (otherwise). Returns the number of entries rewritten.
     */
    @SuppressWarnings("unchecked")
    private <T> int rewrite(TickQueueView<T> queue, long key, boolean hold, long k) {
        LevelChunkTicks<T> container = queue.localtime$containers().get(key);
        if (container == null || container.peek() == null || !queue.localtime$tickCheck().test(key)) {
            return 0;
        }
        List<ScheduledTick<T>> found = (List<ScheduledTick<T>>) (List<?>) hits;
        found.clear();
        hitSteps.clear();
        container.removeIf(t -> {
            int n = stepsAt(t.pos());
            if (hold ? ScheduledTickRule.held(n) : n >= 2) {
                found.add(t);
                hitSteps.add(n);
                return true;
            }
            return false;
        });
        int count = found.size();
        if (count == 0) {
            return 0;
        }
        for (int i = 0; i < count; i++) {
            ScheduledTick<T> t = found.get(i);
            long trigger = hold
                    ? ScheduledTickRule.hold(t.triggerTick(), k)
                    : t.triggerTick() - ScheduledTickRule.rebaseShift(hitSteps.getInt(i));
            container.schedule(new ScheduledTick<>(t.type(), t.pos(), trigger, t.priority(), t.subTickOrder()));
        }
        found.clear();
        publishHead(queue, key, container);
        return count;
    }

    /** Sets vanilla's {@code nextTickForContainer} entry of a container to its current head, as {@code clearArea} does. */
    private static <T> void publishHead(TickQueueView<T> queue, long key, LevelChunkTicks<T> container) {
        ScheduledTick<T> head = container.peek();
        if (head == null) {
            queue.localtime$nextTicks().remove(key);
        } else {
            queue.localtime$nextTicks().put(key, head.triggerTick());
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // S3

    /** One extra round of one queue (the driver's step). */
    @SuppressWarnings("unchecked")
    private <T> void pull(TickQueueView<T> queue, BiConsumer<BlockPos, T> ticker) {
        int round = scheduler.currentRound();
        if (round < 2) {
            return;
        }
        long k = level.getGameTime();
        long horizon = k + round - 1; // ScheduledTickRule.pulled: nothing triggering later is pulled this round
        List<ScheduledTick<T>> candidates = (List<ScheduledTick<T>>) (List<?>) hits;
        candidates.clear();
        ObjectIterator<Long2IntMap.Entry> it = fastChunks.long2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            Long2IntMap.Entry e = it.next();
            if (e.getIntValue() < round) {
                continue; // no field touching this chunk earns this round
            }
            long key = e.getLongKey();
            LevelChunkTicks<T> container = queue.localtime$containers().get(key);
            if (container == null) {
                continue;
            }
            // The head has the earliest trigger (vanilla's DRAIN_ORDER): if it is past the horizon, nothing here is
            // pulled. Only for the pull; S1 and S5 adjust future entries and scan every entry.
            ScheduledTick<T> head = container.peek();
            if (head == null || head.triggerTick() > horizon || !queue.localtime$tickCheck().test(key)) {
                continue;
            }
            int before = candidates.size();
            container.removeIf(t -> {
                // The deadline first (part of pulled), so future entries cost no field lookup.
                if (t.triggerTick() <= horizon
                        && ScheduledTickRule.pulled(t.triggerTick(), k, round, stepsAt(t.pos()))) {
                    candidates.add(t);
                    return true;
                }
                return false;
            });
            if (candidates.size() != before) {
                publishHead(queue, key, container);
            }
        }
        if (candidates.isEmpty()) {
            return;
        }
        List<ScheduledTick<T>> rest = (List<ScheduledTick<T>>) (List<?>) leftovers;
        rest.clear();
        ScheduledTickRule.orderAndLimit(candidates, ScheduledTick.INTRA_TICK_DRAIN_ORDER, ScheduledTickRule.ROUND_LIMIT,
                rest);
        for (int i = 0, n = rest.size(); i < n; i++) {
            ScheduledTick<T> t = rest.get(i); // over the limit: back where it was, unchanged
            long key = ChunkPos.asLong(t.pos());
            LevelChunkTicks<T> container = queue.localtime$containers().get(key);
            if (container != null) {
                container.schedule(t);
                publishHead(queue, key, container);
            }
        }
        rest.clear();
        Queue<ScheduledTick<T>> toRun = queue.localtime$toRunThisTick();
        if (!toRun.isEmpty()) {
            // Never expected: vanilla's collection is cleaned up after its own phase. Do not mix with it.
            LocalTime.LOGGER.error("LocalTime: scheduled-tick queue busy in an extra round; {} entries put back",
                    candidates.size());
            for (ScheduledTick<T> t : candidates) {
                LevelChunkTicks<T> container = queue.localtime$containers().get(ChunkPos.asLong(t.pos()));
                if (container != null) {
                    container.schedule(t);
                    publishHead(queue, ChunkPos.asLong(t.pos()), container);
                }
            }
            candidates.clear();
            return;
        }
        toRun.addAll(candidates);
        pulled += candidates.size();
        candidates.clear();
        ProfilerFiller profiler = level.getProfiler();
        profiler.push("localtimeScheduled");
        boolean savedHandling = access.localtime$handlingTick();
        access.localtime$setHandlingTick(true);
        try {
            queue.localtime$runCollected(ticker);
        } finally {
            queue.localtime$cleanupAfterTick();
            access.localtime$setHandlingTick(savedHandling);
            profiler.pop();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // S4

    @Override
    public <T> ScheduledTick<T> onSchedule(ScheduledTick<T> tick) {
        if (!driverAdded) {
            return tick;
        }
        int round = LevelStepper.schedulingRound(level); // W3d: r - 1 during a player's living step P_(r-1)
        if (round < 2) {
            return tick;
        }
        long shift = ScheduledTickRule.scheduleShift(round, stepsAt(tick.pos()));
        if (shift == 0) {
            return tick;
        }
        return new ScheduledTick<>(tick.type(), tick.pos(), tick.triggerTick() + shift, tick.priority(),
                tick.subTickOrder());
    }

    // ---------------------------------------------------------------------------------------------------------------
    // S11: redstone torch burnout on local time

    /**
     * S11: the "toggled too often" list for a redstone torch at {@code pos}: one list per field owner, kept apart from
     * vanilla's level-wide list, with toggle times in that field's local steps; {@code null} (vanilla's list) outside
     * every field or without a stepper.
     */
    public static List<RedstoneTorchBlock.Toggle> torchToggles(Level level, BlockPos pos) {
        ScheduledTickStepper s = level instanceof ServerLevel sl ? forLevel(sl) : null;
        Field f = s == null ? null : s.index.resolveBlock(pos.getX(), pos.getY(), pos.getZ());
        return f == null ? null : s.torchToggles.computeIfAbsent(f.owner(), o -> new ArrayList<>());
    }

    /**
     * S11: the time a redstone torch at {@code pos} reads: inside a field, the field's local step being taken (steps
     * before this tick plus the current round); otherwise {@code vanilla}.
     */
    public static long torchTime(Level level, BlockPos pos, long vanilla) {
        ScheduledTickStepper s = level instanceof ServerLevel sl ? forLevel(sl) : null;
        Field f = s == null ? null : s.index.resolveBlock(pos.getX(), pos.getY(), pos.getZ());
        if (f == null) {
            return vanilla;
        }
        int round = s.scheduler.isRunning() ? s.scheduler.currentRound() : 1;
        return s.clocks.fieldClocks().elapsedBefore(f.owner()) + round;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests and diagnostics

    /** Entries held by S1 in {@code level}'s current (or last) tick; 0 without a stepper. */
    public static int heldEntries(ServerLevel level) {
        ScheduledTickStepper s = forLevel(level);
        return s == null ? 0 : s.held;
    }

    /** Entries pulled by S3 in {@code level}'s current (or last) tick; 0 without a stepper. */
    public static int pulledEntries(ServerLevel level) {
        ScheduledTickStepper s = forLevel(level);
        return s == null ? 0 : s.pulled;
    }

    /** Entries rebased by S5 in {@code level}'s current (or last) tick; 0 without a stepper. */
    public static int rebasedEntries(ServerLevel level) {
        ScheduledTickStepper s = forLevel(level);
        return s == null ? 0 : s.rebased;
    }
}
