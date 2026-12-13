package localfieldtime.step.block;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

/**
 * Views of vanilla ticker internals that {@link BlockEntityStepper} needs, implemented by mixins on the vanilla
 * classes.
 */
public final class TickerViews {
    private TickerViews() {
    }

    /**
     * Implemented by {@code LevelChunk.RebindableTickingBlockEntityWrapper}, the live ticking wrapper that
     * {@code Level.blockEntityTickers} holds. Vanilla rebinds it to a new bound ticker when the block state at its
     * position changes (for example a furnace lighting) and to a null ticker when the block entity is removed or its
     * chunk unloads.
     */
    public interface Wrapper {
        /** The ticker this wrapper currently delegates to. */
        TickingBlockEntity localfieldtime$bound();

        /**
         * While this wrapper is bound to another mod's stand-in ticker (such as Lithium's sleeping ticker): the block
         * entity it had before; {@code null} while bound to a vanilla bound ticker.
         */
        BlockEntity localfieldtime$lastBlockEntity();

        void localfieldtime$setLastBlockEntity(BlockEntity blockEntity);

        /** Vanilla's {@code rebind}: binds this wrapper to {@code next}. For GameTests that stand in for a mod. */
        void localfieldtime$rebind(TickingBlockEntity next);
    }

    /** Implemented by {@code LevelChunk.BoundTickingBlockEntity}: one block entity with its ticker. */
    public interface Bound {
        BlockEntity localfieldtime$blockEntity();
    }

    /** Implemented by {@code LevelChunk}: its live wrapper per block position ({@code tickersInLevel}). */
    public interface ChunkTickers {
        Map<BlockPos, ?> localfieldtime$tickersInLevel();

        /**
         * Vanilla's {@code LevelChunk.isTicking(pos)}: the check {@code BoundTickingBlockEntity.tick} makes before it
         * calls the block entity's ticker (inside the world border and, on a server, the chunk is block-ticking and
         * its entities are loaded). Loads nothing.
         */
        boolean localfieldtime$isTicking(BlockPos pos);
    }

    /** Implemented by {@code HopperBlockEntity}: the round of its last step and the steps it earned in that tick. */
    public interface HopperStep {
        void localfieldtime$setStep(int round, int earnedSteps);

        int localfieldtime$round();

        int localfieldtime$earnedSteps();
    }

    /**
     * The block entity a live wrapper is bound to now, or {@code null} if {@code ticker} is not a chunk's live wrapper
     * or is bound to the null ticker (removed or unloaded).
     */
    public static BlockEntity blockEntityOf(TickingBlockEntity ticker) {
        if (ticker instanceof Wrapper w) {
            return boundBlockEntity(w.localfieldtime$bound());
        }
        return null;
    }

    /** The block entity of a bound ticker, or {@code null} for any other ticker (including the null ticker). */
    public static BlockEntity boundBlockEntity(TickingBlockEntity bound) {
        return bound instanceof Bound b ? b.localfieldtime$blockEntity() : null;
    }
}
