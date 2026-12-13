package localfieldtime.mixin.level;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.Queue;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import localfieldtime.step.world.TickQueueView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Hooks {@code LevelTicks.schedule} (a level's block and fluid queues) and exposes the queue's private state
 * ({@link TickQueueView}). The schedule hook object is attached only while the level has a field, so without one the
 * handler is a field read and a null check.
 */
@Mixin(LevelTicks.class)
public abstract class LevelTicksMixin<T> implements TickQueueView<T> {
    @Shadow
    @Final
    private LongPredicate tickCheck;

    @Shadow
    @Final
    private Long2ObjectMap<LevelChunkTicks<T>> allContainers;

    @Shadow
    @Final
    private Long2LongMap nextTickForContainer;

    @Shadow
    @Final
    private Queue<ScheduledTick<T>> toRunThisTick;

    @Unique
    private TickQueueView.ScheduleHook localfieldtime$scheduleHook;

    @Shadow
    private void runCollectedTicks(BiConsumer<BlockPos, T> ticker) {
        throw new AssertionError("shadow");
    }

    @Shadow
    private void cleanupAfterTick() {
        throw new AssertionError("shadow");
    }

    /**
     * The argument of {@code schedule(ScheduledTick)} (one method, no bridge), at its head: lets the hook rewrite the
     * trigger of an entry scheduled during an extra round.
     */
    @ModifyVariable(
            method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private ScheduledTick<T> localfieldtime$onSchedule(ScheduledTick<T> tick) {
        TickQueueView.ScheduleHook hook = this.localfieldtime$scheduleHook;
        return hook == null ? tick : hook.onSchedule(tick);
    }

    @Override
    public LongPredicate localfieldtime$tickCheck() {
        return this.tickCheck;
    }

    @Override
    public Long2ObjectMap<LevelChunkTicks<T>> localfieldtime$containers() {
        return this.allContainers;
    }

    @Override
    public Long2LongMap localfieldtime$nextTicks() {
        return this.nextTickForContainer;
    }

    @Override
    public Queue<ScheduledTick<T>> localfieldtime$toRunThisTick() {
        return this.toRunThisTick;
    }

    @Override
    public void localfieldtime$runCollected(BiConsumer<BlockPos, T> ticker) {
        this.runCollectedTicks(ticker);
    }

    @Override
    public void localfieldtime$cleanupAfterTick() {
        this.cleanupAfterTick();
    }

    @Override
    public void localfieldtime$setScheduleHook(TickQueueView.ScheduleHook hook) {
        this.localfieldtime$scheduleHook = hook;
    }
}
