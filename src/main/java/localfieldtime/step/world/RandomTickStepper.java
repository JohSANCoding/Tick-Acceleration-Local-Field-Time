package localfieldtime.step.world;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.ToIntFunction;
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
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;

/**
 * Random ticks inside fields. Round one is vanilla's sampling, with the callbacks suppressed where the field earns no
 * step; in round r each recorded section touched by a field earning r or more steps gets {@code randomTickSpeed} extra
 * draws from this stepper's own random source, running vanilla's loop body where the field earns the round. Steps come
 * from the field clocks, so random ticks and block entities of a field step on the same ticks. Server thread only.
 */
public final class RandomTickStepper {
    /** Test hook for exact counts. */
    public interface Observer {
        /** An extra draw at {@code pos} in round {@code round} (2 or more) was accepted; its callbacks run next. */
        void extraDrawAccepted(ServerLevel level, BlockPos pos, int round);

        /** An ordinary (vanilla, round one) draw at {@code pos} was rejected: neither callback runs. */
        void ordinaryDrawRejected(ServerLevel level, BlockPos pos);
    }

    /** Normally null; set only by tests. */
    private static Observer observer;

    private final ServerLevel level;
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<ChunkTarget> group;
    /** The extra draws' own random source. */
    private final RandomSource draws = RandomSource.createThreadLocalInstance();
    /** Chunks recorded this tick, by packed position. */
    private final LongOpenHashSet recorded = new LongOpenHashSet();
    private final List<ChunkTarget> pool = new ArrayList<>();
    private int poolUsed;
    private final ToIntFunction<Field> stepsOf = this::steps;

    private FieldIndex index = FieldIndex.EMPTY;
    private BlockEntityStepper clocks;
    /** Section-coordinate box around every field of this tick (one section wider on each side). */
    private int minSx;
    private int maxSx;
    private int minSy;
    private int maxSy;
    private int minSz;
    private int maxSz;

    /** This tick's counts (reset when the next tick begins). */
    private int acceptedExtraDraws;
    private int rejectedOrdinaryDraws;

    public RandomTickStepper(ServerLevel level, RoundScheduler scheduler) {
        this.level = level;
        this.scheduler = scheduler;
        this.group = scheduler.addGroup("random", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(ChunkTarget target) {
                return RandomTickStepper.this.stillEligible(target);
            }

            @Override
            public void step(ChunkTarget target) {
                RandomTickStepper.this.extraRound(target);
            }
        });
    }

    /** The random-tick stepper of {@code level}, or {@code null} while no field is active there. */
    public static RandomTickStepper forLevel(ServerLevel level) {
        LevelStepper stepper = ((StepLevel) level).localfieldtime$stepper();
        return stepper == null ? null : stepper.randomTicks();
    }

    /** Starts this level's tick. Called from {@link LevelStepper}'s begin, after the field clocks have advanced. */
    public void begin(FieldIndex index, BlockEntityStepper clocks) {
        this.index = index;
        this.clocks = clocks;
        recorded.clear();
        for (int i = 0; i < poolUsed; i++) {
            pool.get(i).chunk = null;
        }
        poolUsed = 0;
        acceptedExtraDraws = 0;
        rejectedOrdinaryDraws = 0;
        minSx = minSy = minSz = Integer.MAX_VALUE;
        maxSx = maxSy = maxSz = Integer.MIN_VALUE;
        List<Field> fields = index.fields();
        for (int i = 0, n = fields.size(); i < n; i++) {
            Field f = fields.get(i);
            double r = f.radius();
            // One section wider: the index also buckets a section whose closed box the sphere just reaches.
            minSx = Math.min(minSx, SectionPos.blockToSectionCoord(Mth.floor(f.x() - r)) - 1);
            maxSx = Math.max(maxSx, SectionPos.blockToSectionCoord(Mth.floor(f.x() + r)) + 1);
            minSy = Math.min(minSy, SectionPos.blockToSectionCoord(Mth.floor(f.y() - r)) - 1);
            maxSy = Math.max(maxSy, SectionPos.blockToSectionCoord(Mth.floor(f.y() + r)) + 1);
            minSz = Math.min(minSz, SectionPos.blockToSectionCoord(Mth.floor(f.z() - r)) - 1);
            maxSz = Math.max(maxSz, SectionPos.blockToSectionCoord(Mth.floor(f.z() + r)) + 1);
        }
    }

    private int steps(Field field) {
        return clocks.fieldSteps(field);
    }

    /** Steps of the field governing block {@code (x, y, z)} this tick, or {@link RandomTickRule#NOT_COVERED}. */
    private int stepsAt(int x, int y, int z) {
        Field f = index.resolveBlock(x, y, z);
        return f == null ? RandomTickRule.NOT_COVERED : steps(f);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Hooks called by ServerLevelRandomTickMixin

    /**
     * Whether vanilla's ordinary block or fluid callback at {@code pos} runs. {@code count} is false for the fluid
     * callback of a draw whose block callback was also due, so each rejected draw is counted once.
     */
    public boolean ordinaryDraw(BlockPos pos, boolean count) {
        if (!level.tickRateManager().runsNormally()
                || RandomTickRule.ordinaryRuns(stepsAt(pos.getX(), pos.getY(), pos.getZ()))) {
            return true;
        }
        if (count) {
            rejectedOrdinaryDraws++;
            Observer o = observer;
            if (o != null) {
                o.ordinaryDrawRejected(level, pos.immutable());
            }
        }
        return false;
    }

    /** Called at the end of every {@code ServerLevel.tickChunk}; records the chunk for extra rounds. */
    public void chunkTicked(LevelChunk chunk, int randomTickSpeed) {
        if (randomTickSpeed <= 0 || scheduler.isRunning() || !level.tickRateManager().runsNormally()) {
            return;
        }
        ChunkPos cp = chunk.getPos();
        if (cp.x() < minSx || cp.x() > maxSx || cp.z() < minSz || cp.z() > maxSz) {
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        ChunkTarget target = null;
        int chunkSteps = 0;
        for (int i = 0; i < sections.length; i++) {
            int sy = chunk.getSectionYFromSectionIndex(i);
            if (sy < minSy || sy > maxSy) {
                continue;
            }
            int s = index.maxOverSection(cp.x(), sy, cp.z(), stepsOf, RandomTickRule.NOT_COVERED);
            if (s < 2) {
                continue; // no field touches it, or none earns an extra round
            }
            if (target == null) {
                if (!recorded.add(cp.pack())) {
                    return; // already recorded this tick
                }
                target = nextTarget(chunk, randomTickSpeed);
            }
            target.addSection(i, s);
            chunkSteps = Math.max(chunkSteps, s);
        }
        if (target != null) {
            group.add(target, chunkSteps);
        }
    }

    private ChunkTarget nextTarget(LevelChunk chunk, int randomTickSpeed) {
        ChunkTarget t;
        if (poolUsed < pool.size()) {
            t = pool.get(poolUsed);
        } else {
            t = new ChunkTarget();
            pool.add(t);
        }
        poolUsed++;
        t.chunk = chunk;
        t.x = chunk.getPos().x();
        t.z = chunk.getPos().z();
        t.speed = randomTickSpeed;
        t.count = 0;
        return t;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Extra rounds

    /** Still the chunk the chunk source holds for that position. Never loads a chunk. */
    private boolean stillEligible(ChunkTarget t) {
        return t.chunk != null && level.getChunkSource().getChunkNow(t.x, t.z) == t.chunk;
    }

    /**
     * One extra round of one recorded chunk, with {@code ServerLevel.handlingTick} true as in vanilla's random-tick
     * phase, restored afterwards.
     */
    private void extraRound(ChunkTarget t) {
        ScheduledTickLevel access = (ScheduledTickLevel) level;
        boolean savedHandling = access.localfieldtime$handlingTick();
        access.localfieldtime$setHandlingTick(true);
        try {
            extraDraws(t);
        } finally {
            access.localfieldtime$setHandlingTick(savedHandling);
        }
    }

    private void extraDraws(ChunkTarget t) {
        int round = scheduler.currentRound();
        LevelChunk chunk = t.chunk;
        LevelChunkSection[] sections = chunk.getSections();
        int minX = SectionPos.sectionToBlockCoord(t.x);
        int minZ = SectionPos.sectionToBlockCoord(t.z);
        ProfilerFiller profiler = Profiler.get();
        for (int k = 0; k < t.count; k++) {
            if (t.sectionSteps[k] < round) {
                continue; // no field touching this section earns this round: every draw would do nothing
            }
            int i = t.sectionIndex[k];
            LevelChunkSection section = sections[i];
            if (!section.isRandomlyTicking()) {
                continue;
            }
            int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (int n = 0; n < t.speed; n++) {
                int bits = draws.nextInt(4096);
                int dx = RandomTickRule.offsetX(bits);
                int dy = RandomTickRule.offsetY(bits);
                int dz = RandomTickRule.offsetZ(bits);
                int x = minX + dx;
                int y = minY + dy;
                int z = minZ + dz;
                if (!RandomTickRule.extraRuns(stepsAt(x, y, z), round)) {
                    continue;
                }
                BlockPos pos = new BlockPos(x, y, z);
                acceptedExtraDraws++;
                Observer o = observer;
                if (o != null) {
                    o.extraDrawAccepted(level, pos, round);
                }
                // Vanilla's loop body (ServerLevel.tickChunk): the fluid state comes from the block state read here.
                profiler.push("randomTick");
                BlockState blockState = section.getBlockState(dx, dy, dz);
                if (blockState.isRandomlyTicking()) {
                    blockState.randomTick(level, pos, level.getRandom());
                }
                FluidState fluidState = blockState.getFluidState();
                if (fluidState.isRandomlyTicking()) {
                    fluidState.randomTick(level, pos, level.getRandom());
                }
                profiler.pop();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests and diagnostics

    /** Sets (or clears, with {@code null}) the test observer. Server thread only. */
    public static void setObserver(Observer newObserver) {
        observer = newObserver;
    }

    /** Extra draws accepted in {@code level}'s current (or, between ticks, last) tick; 0 without a stepper. */
    public static int acceptedExtraDraws(ServerLevel level) {
        RandomTickStepper s = forLevel(level);
        return s == null ? 0 : s.acceptedExtraDraws;
    }

    /** Ordinary draws rejected in {@code level}'s current (or, between ticks, last) tick; 0 without a stepper. */
    public static int rejectedOrdinaryDraws(ServerLevel level) {
        RandomTickStepper s = forLevel(level);
        return s == null ? 0 : s.rejectedOrdinaryDraws;
    }

    /** Steps {@code field} earns in {@code level}'s current tick; -1 without a stepper. */
    public static int fieldSteps(ServerLevel level, Field field) {
        RandomTickStepper s = forLevel(level);
        return s == null || s.clocks == null ? -1 : s.steps(field);
    }

    /** One chunk recorded for extra rounds in this tick. Pooled. */
    static final class ChunkTarget {
        LevelChunk chunk;
        int x;
        int z;
        int speed;
        int count;
        int[] sectionIndex = new int[4];
        int[] sectionSteps = new int[4];

        void addSection(int index, int steps) {
            if (count == sectionIndex.length) {
                sectionIndex = Arrays.copyOf(sectionIndex, count * 2);
                sectionSteps = Arrays.copyOf(sectionSteps, count * 2);
            }
            sectionIndex[count] = index;
            sectionSteps[count] = steps;
            count++;
        }

        @Override
        public String toString() {
            return "ChunkTarget[" + x + ", " + z + ", sections=" + count + "]";
        }
    }
}
