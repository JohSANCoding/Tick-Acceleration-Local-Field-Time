package localfieldtime.step.world;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.Queue;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Implemented by every {@code LevelTicks} through {@code LevelTicksMixin}: views of vanilla's private queue state, the
 * two private steps of its own tick that extra rounds reuse, and the per-queue slot for the schedule hook. No chunk is
 * ever loaded through any of these.
 */
public interface TickQueueView<T> {
    /** Vanilla's {@code tickCheck}: whether the chunk's container would be collected by vanilla this tick. */
    LongPredicate localfieldtime$tickCheck();

    /** Vanilla's {@code allContainers}, by packed chunk position. */
    Long2ObjectMap<LevelChunkTicks<T>> localfieldtime$containers();

    /** Vanilla's {@code nextTickForContainer}, by packed chunk position. */
    Long2LongMap localfieldtime$nextTicks();

    /** Vanilla's {@code toRunThisTick}: the collected entries {@code willTickThisTick} answers for. */
    Queue<ScheduledTick<T>> localfieldtime$toRunThisTick();

    /** Vanilla's private {@code runCollectedTicks}. */
    void localfieldtime$runCollected(BiConsumer<BlockPos, T> ticker);

    /** Vanilla's private {@code cleanupAfterTick}. */
    void localfieldtime$cleanupAfterTick();

    /** Sets (or, with {@code null}, removes) the hook applied to every entry scheduled through this queue. */
    void localfieldtime$setScheduleHook(ScheduleHook hook);

    /** Rewrites an entry about to be scheduled into a level's queue. */
    interface ScheduleHook {
        <T> ScheduledTick<T> onSchedule(ScheduledTick<T> tick);
    }
}
