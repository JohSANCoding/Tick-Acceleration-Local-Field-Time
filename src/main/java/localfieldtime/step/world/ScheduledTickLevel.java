package localfieldtime.step.world;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;

/**
 * Implemented by every {@code ServerLevel} through {@code ServerLevelScheduledTickMixin}: vanilla's private
 * {@code handlingTick} flag, block-event set and the three private per-entry runners that vanilla's own scheduled-tick
 * and block-event phases use.
 */
public interface ScheduledTickLevel {
    boolean localfieldtime$handlingTick();

    void localfieldtime$setHandlingTick(boolean value);

    /** Vanilla's queued block events, in insertion order (de-duplicated). */
    ObjectLinkedOpenHashSet<BlockEventData> localfieldtime$blockEvents();

    /** Vanilla's private {@code doBlockEvent}: whether the event ran and is to be sent to clients. */
    boolean localfieldtime$doBlockEvent(BlockEventData event);

    /** Vanilla's private {@code tickBlock}. */
    void localfieldtime$tickBlock(BlockPos pos, Block block);

    /** Vanilla's private {@code tickFluid}. */
    void localfieldtime$tickFluid(BlockPos pos, Fluid fluid);
}
