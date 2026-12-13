package localfieldtime.step.world;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.function.BiConsumer;
import localfieldtime.LocalFieldTime;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.step.LevelStepper;
import localfieldtime.step.RoundScheduler;
import localfieldtime.step.StepLevel;
import localfieldtime.step.block.BlockEntityStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Scheduled block and fluid ticks inside fields. Entries never leave vanilla's queues: for a position in a field,
 * {@code trigger - now} is the remaining delay in local steps, kept by a hold on slow ticks, a shift of ticks scheduled
 * in extra rounds and a rebase after the last round, while extra rounds pull due entries into vanilla's own runner.
 * There is no side state, so saving and unloading need nothing. Owned by {@link LevelStepper}; server thread only.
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
    /**
     * Whether the level runs normally this tick, read once at the start of the tick: a freeze arriving mid-tick must
     * not leave entries pulled or shifted but not rebased.
     */
    private boolean running;
    /** Whether this tick's drivers were added; gates the scheduling shift and the rebase. */
    private boolean driverAdded;
    /** The largest steps any field earns this tick. */
    private int maxSteps;
    /** Chunks touched by a field that earns zero steps this tick. */
    private final LongOpenHashSet zeroChunks = new LongOpenHashSet();
    /** Chunks touched by a field that earns two or more steps this tick, with the largest such steps. */
    private final Long2IntOpenHashMap fastChunks = new Long2IntOpenHashMap();

    // Scratch, reused.
    private final List<ScheduledTick<?>> hits = new ArrayList<>();
    private final IntArrayList hitSteps = new IntArrayList();
    private final List<ScheduledTick<?>> leftovers = new ArrayList<>();
    /** Redstone torch burnout on the fields' local time. */
    private final TorchBurnout torches = new TorchBurnout();

    @SuppressWarnings("unchecked")
    public ScheduledTickStepper(ServerLevel level, RoundScheduler scheduler) {
        this.level = level;
        this.access = (ScheduledTickLevel) level;
        this.scheduler = scheduler;
        this.blockQueue = (TickQueueView<Block>) (Object) level.getBlockTicks();
        this.fluidQueue = (TickQueueView<Fluid>) (Object) level.getFluidTicks();
        this.blockTicker = access::localfieldtime$tickBlock;
        this.fluidTicker = access::localfieldtime$tickFluid;
        this.blocks = scheduler.addGroup("scheduledBlocks", driverStepper(true));
        this.fluids = scheduler.addGroup("scheduledFluids", driverStepper(false));
        blockQueue.localfieldtime$setScheduleHook(this);
        fluidQueue.localfieldtime$setScheduleHook(this);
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
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        return stepper == null ? null : stepper.scheduledTicks();
    }

    /** Detaches the schedule hook from both queues. Called when the level's stepper is dropped. */
    public void dispose() {
        blockQueue.localfieldtime$setScheduleHook(null);
        fluidQueue.localfieldtime$setScheduleHook(null);
        driverAdded = false;
    }

    /**
     * Starts this level's tick. Called from {@link LevelStepper}'s begin, after the scheduler was cleared and the field
     * clocks have advanced.
     */
    public void begin(FieldIndex index, BlockEntityStepper clocks) {
        this.index = index;
        this.clocks = clocks;
        driverAdded = false;
        maxSteps = 0;
        zeroChunks.clear();
        fastChunks.clear();
        torches.begin(clocks);
        running = level.tickRateManager().runsNormally();
        if (!running) {
            return; // while not running nothing is held, pulled, shifted or rebased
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
                long key = ChunkPos.pack(x, z);
                if (steps == 0) {
                    zeroChunks.add(key);
                } else if (fastChunks.get(key) < steps) {
                    fastChunks.put(key, steps);
                }
            }
        }
    }

    FieldIndex index() {
        return index;
    }

    RoundScheduler scheduler() {
        return scheduler;
    }

    /** This tick's block-entity stepper, which holds the field clocks. */
    BlockEntityStepper clocks() {
        return clocks;
    }

    TorchBurnout torches() {
        return torches;
    }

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
    // Hold

    /**
     * Holds every entry of both queues at a position whose field earns no step this tick:
     * {@code trigger := max(trigger, now) + 1}. Called right before vanilla collects the block queue.
     */
    public void holdSlowEntries() {
        if (!running || zeroChunks.isEmpty() || scheduler.isRunning()) {
            return;
        }
        long k = level.getGameTime();
        LongIterator it = zeroChunks.iterator();
        while (it.hasNext()) {
            long key = it.next();
            rewrite(blockQueue, key, true, k);
            rewrite(fluidQueue, key, true, k);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Rebase

    /**
     * Lowers the trigger of every entry at a position earning N >= 2 steps by N - 1. Called once after the last round,
     * whether or not the rounds completed; does nothing unless this tick's driver was added.
     */
    public void rebase() {
        if (!driverAdded) {
            return;
        }
        driverAdded = false;
        long k = level.getGameTime();
        ObjectIterator<Long2IntMap.Entry> it = fastChunks.long2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            long key = it.next().getLongKey();
            rewrite(blockQueue, key, false, k);
            rewrite(fluidQueue, key, false, k);
        }
    }

    /**
     * Rewrites the held ({@code hold}) or rebased entries of chunk {@code key}'s container: removes them and schedules
     * copies on the container itself, never through {@code LevelTicks.schedule}, which would shift them again.
     */
    @SuppressWarnings("unchecked")
    private <T> void rewrite(TickQueueView<T> queue, long key, boolean hold, long k) {
        LevelChunkTicks<T> container = queue.localfieldtime$containers().get(key);
        if (container == null || container.peek() == null || !queue.localfieldtime$tickCheck().test(key)) {
            return;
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
            return;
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
    }

    /** Sets vanilla's {@code nextTickForContainer} entry to the container's current head, as {@code clearArea} does. */
    private static <T> void publishHead(TickQueueView<T> queue, long key, LevelChunkTicks<T> container) {
        ScheduledTick<T> head = container.peek();
        if (head == null) {
            queue.localfieldtime$nextTicks().remove(key);
        } else {
            queue.localfieldtime$nextTicks().put(key, head.triggerTick());
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Extra rounds

    /**
     * One extra round of one queue: pulls due entries at positions earning this round (at most a cap, in vanilla's
     * order) into vanilla's {@code toRunThisTick} and runs them with vanilla's runner, as in vanilla's own phase.
     */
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
            LevelChunkTicks<T> container = queue.localfieldtime$containers().get(key);
            if (container == null) {
                continue;
            }
            // The head has the earliest trigger (vanilla's DRAIN_ORDER): if it is past the horizon, nothing here is
            // pulled. Only for the pull; the hold and the rebase adjust future entries and scan every entry.
            ScheduledTick<T> head = container.peek();
            if (head == null || head.triggerTick() > horizon || !queue.localfieldtime$tickCheck().test(key)) {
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
            long key = ChunkPos.pack(t.pos());
            LevelChunkTicks<T> container = queue.localfieldtime$containers().get(key);
            if (container != null) {
                container.schedule(t);
                publishHead(queue, key, container);
            }
        }
        rest.clear();
        Queue<ScheduledTick<T>> toRun = queue.localfieldtime$toRunThisTick();
        if (!toRun.isEmpty()) {
            // Never expected: vanilla's collection is cleaned up after its own phase. Do not mix with it.
            LocalFieldTime.LOGGER.error(
                    "Local Field Time: scheduled-tick queue busy in an extra round; {} entries put back",
                    candidates.size());
            for (ScheduledTick<T> t : candidates) {
                LevelChunkTicks<T> container = queue.localfieldtime$containers().get(ChunkPos.pack(t.pos()));
                if (container != null) {
                    container.schedule(t);
                    publishHead(queue, ChunkPos.pack(t.pos()), container);
                }
            }
            candidates.clear();
            return;
        }
        toRun.addAll(candidates);
        candidates.clear();
        ProfilerFiller profiler = Profiler.get();
        profiler.push("localfieldtimeScheduled");
        boolean savedHandling = access.localfieldtime$handlingTick();
        access.localfieldtime$setHandlingTick(true);
        try {
            queue.localfieldtime$runCollected(ticker);
        } finally {
            queue.localfieldtime$cleanupAfterTick();
            access.localfieldtime$setHandlingTick(savedHandling);
            profiler.pop();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Scheduling shift

    /**
     * A tick scheduled during the extra rounds at a position earning N steps gets {@code max(0, min(s, N) - 1)} added
     * to its trigger, s being the scheduling round; nothing is added outside the extra rounds or for N of 0 or 1.
     */
    @Override
    public <T> ScheduledTick<T> onSchedule(ScheduledTick<T> tick) {
        if (!driverAdded) {
            return tick;
        }
        // r, or r - 1 while a player's living step runs: that step belongs to the previous round, run at the start of r
        int round = LevelStepper.schedulingRound(level);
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
}
