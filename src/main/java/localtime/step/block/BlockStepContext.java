package localtime.step.block;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The block-entity step being taken right now, for the absolute-time adapters (beacon, conduit, daylight detector) and
 * the hopper adapter: the block entity being stepped and its local time, round and earned steps. Set by
 * {@link BlockEntityStepper} only for the duration of one planned step; only that same block entity sees the local
 * values, everything else sees vanilla's. Server thread only.
 */
public final class BlockStepContext {
    // The step being taken right now, for the absolute-time adapters: the block entity being stepped and its local
    // values. Set only for the duration of one planned step.
    static BlockEntity contextBlockEntity;
    static long contextTime;
    static int contextRound = 1;
    static int contextEarned = 1;

    private BlockStepContext() {
    }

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

    static void setContext(BlockEntity blockEntity, long time, int round, int earned) {
        contextBlockEntity = blockEntity;
        contextTime = time;
        contextRound = round;
        contextEarned = earned;
    }

    static void clearContext() {
        setContext(null, 0L, 1, 1);
    }
}
