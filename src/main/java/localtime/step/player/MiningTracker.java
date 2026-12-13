package localtime.step.player;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One player's server-side mining progress per mining-clock step: the active and the delayed break, each on a
 * {@link MiningProgress}, and the sample the hooked {@code getDestroyProgress} call has just read. One per
 * {@code ServerPlayerGameMode}, created with it; the hooks in {@code ServerPlayerGameModeMixin} pass the vanilla fields
 * each call needs. Server thread only.
 */
public final class MiningTracker {
    /** The active break's accumulated progress. */
    private final MiningProgress active = new MiningProgress();

    /** The delayed break's accumulated progress. */
    private final MiningProgress delayed = new MiningProgress();

    /** The sample just read by the hooked {@code getDestroyProgress} call, for the store that follows it. */
    private float sample;

    /** The block type that sample was read for. */
    private Block sampleBlock;

    /** START: the active break is forgotten (vanilla restarts its count). */
    public void startReset() {
        this.active.reset();
    }

    /**
     * START's sample: a covered START of a block that is not instantly mined seeds the active accumulator with that
     * sample on {@code state}'s block type.
     */
    public void startSample(float sample, BlockState state, ServerPlayer player, int gameTicks) {
        if (sample < MiningProgress.COMPLETE_THRESHOLD && PlayerStepper.coveredThisTick(player)) {
            this.active.seed(sample, gameTicks, state.getBlock());
        }
    }

    /** Keeps the sample just read for {@code state} (STOP's, or a mining-clock call's), for the store that follows. */
    public void keepSample(float sample, BlockState state) {
        this.sample = sample;
        this.sampleBlock = state.getBlock(); // the state vanilla has just sampled
    }

    /**
     * A mining-clock call on which vanilla visits only the pending delayed break: the tracked active break at
     * {@code destroyPos} is sampled once, at this call's speed, or abandoned.
     */
    public void sampleActiveDuringDelay(boolean hasDelayedDestroy, boolean isDestroyingBlock, ServerLevel level,
            BlockPos destroyPos, ServerPlayer player, int gameTicks) {
        MiningProgress progress = this.active;
        if (!hasDelayedDestroy || !isDestroyingBlock || !progress.isTracked()) {
            return;
        }
        if (!level.hasChunkAt(destroyPos)) {
            progress.abandon(); // never load a chunk for this sample (the player was moved away mid-break)
            return;
        }
        BlockState state = level.getBlockState(destroyPos);
        if (state.isAir() || !progress.isOn(state.getBlock())) {
            progress.abandon(); // fix B; vanilla handles the air case when it next visits the break
            return;
        }
        progress.addStep(state.getDestroyProgress(player, player.level(), destroyPos), gameTicks);
    }

    /** STOP's progress: the active accumulator plus the W3b slack, or {@code vanilla} for an untracked break. */
    public float stopValue(float vanilla, ServerPlayer player, boolean isDestroyingBlock, int gameTicks,
            int destroyProgressStart) {
        float sample = this.sample;
        Block block = this.sampleBlock;
        this.sampleBlock = null;
        MiningProgress progress = this.active;
        if (progress.isTracked() && !progress.isOn(block)) {
            progress.abandon(); // fix B: another block type at the position: vanilla's price from now on
        }
        if (!isDestroyingBlock || !progress.isTracked()) {
            if (progress.isAbandoned() || !PlayerStepper.coveredThisTick(player)) {
                return vanilla; // untracked: vanilla's value; no slack
            }
            // Tracking starts here, from vanilla's own value (the same product).
            progress.startFrom(sample, gameTicks - destroyProgressStart + 1, gameTicks, block);
        }
        float value = progress.value();
        int allowance = PlayerStepper.stepsThisTick(player);
        if (AllowanceWindow.miningSlack(allowance) > 0 && value < MiningProgress.STOP_THRESHOLD) {
            int tick = player.server.getTickCount();
            AllowanceWindow window = ((StepPlayer) player).localtime$allowancesOrCreate();
            int slack = window.takeMiningSlack(tick, allowance, progress, sample);
            if (slack > 0) {
                value = progress.valueWith(sample, slack);
            }
        }
        return value;
    }

    /** STOP turns the active break into the delayed one: the accumulator is handed over. */
    public void handOver() {
        this.delayed.copyFrom(this.active);
    }

    /**
     * A mining-clock call's progress: the kept sample is added to the visited break's accumulator ({@code delayed}: the
     * delayed break, otherwise the active one), whose value replaces {@code vanilla}; {@code start} is that break's
     * start tick in vanilla's count.
     */
    public float tickValue(float vanilla, ServerPlayer player, boolean delayed, int gameTicks, int start) {
        MiningProgress progress = delayed ? this.delayed : this.active;
        float sample = this.sample;
        Block block = this.sampleBlock;
        this.sampleBlock = null;
        if (progress.isTracked()) {
            if (!progress.isOn(block)) {
                progress.abandon(); // fix B: another block type at the position
                return vanilla;
            }
            progress.addStep(sample, gameTicks); // at most one sample per call
            return progress.value();
        }
        if (!progress.isAbandoned() && PlayerStepper.coveredThisTick(player)) {
            // Vanilla's value, from now on per step.
            progress.startFrom(sample, gameTicks - start + 1, gameTicks, block);
            return progress.value();
        }
        return vanilla;
    }
}
