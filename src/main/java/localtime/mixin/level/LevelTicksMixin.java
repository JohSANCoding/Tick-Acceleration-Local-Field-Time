package localtime.mixin.level;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.Queue;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import localtime.step.world.TickQueueView;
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
 * Unit W4c's hook in {@code LevelTicks} (both a level's block and its fluid queue), plus read access to its private
 * state ({@link TickQueueView}).
 *
 * <p>{@link #localtime$onSchedule}: the argument of {@code schedule(ScheduledTick)} (javap: one method with descriptor
 * {@code (Lnet/minecraft/world/ticks/ScheduledTick;)V}, no bridge), at its head, {@code require = 1, allow = 1}. Rule
 * S4 rewrites the trigger of an entry scheduled during an extra round. The hook object is attached only to the two
 * queues of a level that has a field ({@code ScheduledTickStepper}) and detached when the field index empties, so with
 * no field the handler is one field read and a null check.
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
    private TickQueueView.ScheduleHook localtime$scheduleHook;

    @Shadow
    private void runCollectedTicks(BiConsumer<BlockPos, T> ticker) {
        throw new AssertionError("shadow");
    }

    @Shadow
    private void cleanupAfterTick() {
        throw new AssertionError("shadow");
    }

    @ModifyVariable(
            method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private ScheduledTick<T> localtime$onSchedule(ScheduledTick<T> tick) {
        TickQueueView.ScheduleHook hook = this.localtime$scheduleHook;
        return hook == null ? tick : hook.onSchedule(tick);
    }

    @Override
    public LongPredicate localtime$tickCheck() {
        return this.tickCheck;
    }

    @Override
    public Long2ObjectMap<LevelChunkTicks<T>> localtime$containers() {
        return this.allContainers;
    }

    @Override
    public Long2LongMap localtime$nextTicks() {
        return this.nextTickForContainer;
    }

    @Override
    public Queue<ScheduledTick<T>> localtime$toRunThisTick() {
        return this.toRunThisTick;
    }

    @Override
    public void localtime$runCollected(BiConsumer<BlockPos, T> ticker) {
        this.runCollectedTicks(ticker);
    }

    @Override
    public void localtime$cleanupAfterTick() {
        this.cleanupAfterTick();
    }

    @Override
    public void localtime$setScheduleHook(TickQueueView.ScheduleHook hook) {
        this.localtime$scheduleHook = hook;
    }
}
