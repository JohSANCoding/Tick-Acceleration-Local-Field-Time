package localfieldtime.step.block;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

/**
 * The wrappers that joined one level's ticker list during the current tick (added, or rebound to another block
 * entity), and among them the block entities waking up from another mod's stand-in ticker (Lithium's sleeping block
 * entities). Such a wrapper has no plan for this tick. Owned by the level's {@link BlockEntityStepper}; cleared every
 * tick. Server thread only.
 */
final class TickerJoins {
    /** Wrappers added or rebound to another block entity during this tick. Cleared every tick. */
    private final ReferenceOpenHashSet<TickingBlockEntity> joined = new ReferenceOpenHashSet<>();
    /** Wrappers of {@link #joined} that are a block entity waking up from another mod's stand-in ticker. */
    private final ReferenceOpenHashSet<TickingBlockEntity> woken = new ReferenceOpenHashSet<>();

    /** Forgets the last tick's joins and wakes. */
    void clear() {
        joined.clear();
        woken.clear();
    }

    /** {@code ticker} joined during this tick. */
    void join(TickingBlockEntity ticker) {
        joined.add(ticker);
    }

    /** {@code ticker}, which joined during this tick, is a block entity waking up. */
    void wake(TickingBlockEntity ticker) {
        woken.add(ticker);
    }

    boolean joined(TickingBlockEntity ticker) {
        return joined.contains(ticker);
    }

    boolean woken(TickingBlockEntity ticker) {
        return woken.contains(ticker);
    }

    /**
     * Records, on a chunk's live wrapper being rebound from a ticker bound to {@code previousEntity} to one bound to
     * {@code nextEntity} ({@code null}: not a vanilla bound ticker), the block entity it last had, and returns whether
     * the rebind is a wake: from a stand-in back to the block entity the wrapper had before.
     */
    static boolean rebindIsWake(TickingBlockEntity wrapper, BlockEntity previousEntity, BlockEntity nextEntity) {
        boolean wake = false;
        if (wrapper instanceof TickerViews.Wrapper view) {
            if (nextEntity == null) {
                if (previousEntity != null) {
                    // Bound to a stand-in: remember the block entity (kept from one stand-in to the next).
                    view.localfieldtime$setLastBlockEntity(previousEntity);
                }
            } else {
                wake = previousEntity == null && view.localfieldtime$lastBlockEntity() == nextEntity;
                view.localfieldtime$setLastBlockEntity(null); // bound again: hold no replaced block entity
            }
        }
        return wake;
    }
}
