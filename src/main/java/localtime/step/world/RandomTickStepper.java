package localtime.step.world;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.ToIntFunction;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.FieldClocks;
import localtime.step.LevelStepper;
import localtime.step.RoundScheduler;
import localtime.step.StepLevel;
import localtime.step.block.BlockEntityStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;

/**
 * Unit W4b: random ticks inside fields (Local-Time.md, page 4, "Random ticks"). Owned by the level's
 * {@link LevelStepper}, so it exists exactly while the level's field index is non-empty; its phase group
 * ({@code "random"}) runs after the scheduled-tick groups and before block events, entities and block entities, as in
 * vanilla's tick (unit W4c, rule S9).
 *
 * <p><b>Steps.</b> A field earns this tick the steps of its field clock ({@link FieldClocks#steps}, the same number its
 * block entities start from), so a field's random ticks and its block entities step on the same outer ticks, except
 * for a block entity that kept its own phase across a change of governing owner. A block position is governed by
 * {@link FieldIndex#resolveBlock}.
 *
 * <p><b>This departs from page 4,</b> which rejects each ordinary draw in a slow field with probability
 * {@code 1 - rate} (decision D35). Here a slow field takes all of its draws on its stepping ticks and none on the
 * others, so "steps times vanilla's chance" holds as an average over complete phase cycles with stable coverage. A
 * crop covered only during three zero-step ticks at 1/4x gets no chance in that window; one covered only on the
 * stepping tick gets a full tick's chance.
 *
 * <p><b>Round one</b> is vanilla's own sampling in {@code ServerLevel.tickChunk}: same draw count, same position
 * generator. {@code ServerLevelRandomTickMixin} conditions vanilla's block and fluid callbacks on
 * {@link #ordinaryDraw}: a draw at a position whose field earns zero steps this tick runs neither; every other draw is
 * vanilla's.
 *
 * <p><b>Rounds 2 and up.</b> At the end of {@code tickChunk} ({@link #chunkTicked}) a chunk with at least one section
 * that a field earning two or more steps touches is recorded once per tick, with vanilla's {@code randomTickSpeed},
 * the sections such fields touch and the largest steps per section. In round {@code r} the chunk is skipped unless the
 * chunk source still holds the same chunk object for its position ({@code getChunkNow}, which loads nothing); then
 * every recorded section whose largest steps are at least {@code r} and which is randomly ticking now gets
 * {@code randomTickSpeed} draws, uniform over its 16x16x16 blocks, from this stepper's own random source (not
 * {@code Level.randValue}, not {@code level.random}). A draw whose governing field earns at least {@code r} steps runs
 * vanilla's loop body there (live block state, block callback, then the fluid state of that same block state and the
 * fluid callback, both with {@code level.random}); any other draw does nothing. A section in which no field earns
 * {@code r} steps would only make draws that do nothing, so it is not sampled in that round.
 *
 * <p>Thunder and precipitation are left at vanilla's rate. While the level does not run normally nothing is rejected
 * and nothing is recorded (vanilla does not random-tick then anyway).
 *
 * <p><b>Cost.</b> With no field in the level there is no stepper: the three hooks are a null check each. With a field:
 * per ordinary draw that would run a callback, one {@link FieldIndex#resolveBlock} (a miss is one hash probe) and, inside
 * a field, one field-clock lookup; per random-ticked chunk, four integer compares when it lies outside the fields'
 * bounding box, otherwise one section-bucket probe per section in the fields' vertical range; per recorded section and
 * round, {@code randomTickSpeed} draws, each one {@code nextInt} and one {@code resolveBlock}.
 *
 * <p>Server thread only.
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
    private final RandomSource draws = RandomSource.createNewThreadLocalInstance();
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
        LevelStepper stepper = ((StepLevel) level).localtime$stepper();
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
     * Rule R2: whether vanilla's ordinary block or fluid callback at {@code pos} runs. Both wrappers ask; the answer
     * depends only on the position. {@code count} is false for the fluid callback of a draw whose block callback was
     * also due (and was counted there), so each rejected draw is counted once.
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

    /** Rule R3: called at the end of every {@code ServerLevel.tickChunk}; records the chunk for extra rounds. */
    public void chunkTicked(LevelChunk chunk, int randomTickSpeed) {
        if (randomTickSpeed <= 0 || scheduler.isRunning() || !level.tickRateManager().runsNormally()) {
            return;
        }
        ChunkPos cp = chunk.getPos();
        if (cp.x < minSx || cp.x > maxSx || cp.z < minSz || cp.z > maxSz) {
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
            int s = index.maxOverSection(cp.x, sy, cp.z, stepsOf, RandomTickRule.NOT_COVERED);
            if (s < 2) {
                continue; // no field touches it, or none earns an extra round
            }
            if (target == null) {
                if (!recorded.add(cp.toLong())) {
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
        t.x = chunk.getPos().x;
        t.z = chunk.getPos().z;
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
     * phase (unit W4c, rule S9), restored afterwards.
     */
    private void extraRound(ChunkTarget t) {
        ScheduledTickLevel access = (ScheduledTickLevel) level;
        boolean savedHandling = access.localtime$handlingTick();
        access.localtime$setHandlingTick(true);
        try {
            extraDraws(t);
        } finally {
            access.localtime$setHandlingTick(savedHandling);
        }
    }

    private void extraDraws(ChunkTarget t) {
        int round = scheduler.currentRound();
        LevelChunk chunk = t.chunk;
        LevelChunkSection[] sections = chunk.getSections();
        int minX = SectionPos.sectionToBlockCoord(t.x);
        int minZ = SectionPos.sectionToBlockCoord(t.z);
        ProfilerFiller profiler = level.getProfiler();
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
                    blockState.randomTick(level, pos, level.random);
                }
                FluidState fluidState = blockState.getFluidState();
                if (fluidState.isRandomlyTicking()) {
                    fluidState.randomTick(level, pos, level.random);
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
