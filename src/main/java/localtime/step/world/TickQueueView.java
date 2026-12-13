package localtime.step.world;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.Queue;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Implemented by every {@code LevelTicks} through {@code localtime.mixin.level.LevelTicksMixin} (unit W4c). Views of vanilla's
 * private queue state, the two private steps of its own tick that W4c reuses for extra rounds, and the per-queue slot
 * for the schedule hook (rule S4). No chunk is ever loaded through any of these.
 *
 * <p>Method names carry the {@code localtime$} prefix so they cannot collide with vanilla or other mods.
 */
public interface TickQueueView<T> {
    /** Vanilla's {@code tickCheck}: whether the chunk's container would be collected by vanilla this tick. */
    LongPredicate localtime$tickCheck();

    /** Vanilla's {@code allContainers}, by packed chunk position. */
    Long2ObjectMap<LevelChunkTicks<T>> localtime$containers();

    /** Vanilla's {@code nextTickForContainer}, by packed chunk position. */
    Long2LongMap localtime$nextTicks();

    /** Vanilla's {@code toRunThisTick}: the collected entries {@code willTickThisTick} answers for. */
    Queue<ScheduledTick<T>> localtime$toRunThisTick();

    /** Vanilla's private {@code runCollectedTicks}. */
    void localtime$runCollected(BiConsumer<BlockPos, T> ticker);

    /** Vanilla's private {@code cleanupAfterTick}. */
    void localtime$cleanupAfterTick();

    /** Sets (or, with {@code null}, removes) the hook applied to every entry scheduled through this queue. */
    void localtime$setScheduleHook(ScheduleHook hook);

    /** Rewrites an entry about to be scheduled into a level's queue (rule S4). */
    interface ScheduleHook {
        <T> ScheduledTick<T> onSchedule(ScheduledTick<T> tick);
    }
}
