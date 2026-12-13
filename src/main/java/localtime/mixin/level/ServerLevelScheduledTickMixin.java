package localtime.mixin.level;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.util.function.BooleanSupplier;
import localtime.step.world.ScheduledTickLevel;
import localtime.step.world.ScheduledTickStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W4c's hook in {@code ServerLevel}, plus access to vanilla's private {@code handlingTick}, block-event set and
 * per-entry runners ({@link ScheduledTickLevel}).
 *
 * <p>{@link #localtime$holdSlowEntries}: rule S1, right before the first {@code LevelTicks.tick(JILBiConsumer)V} call
 * in {@code tick(BooleanSupplier)} (javap: two calls, ordinal 0 = the block queue at bytecode 236, ordinal 1 = the
 * fluid queue at 263; {@code require = 1, allow = 1}), so the hold is applied to both queues at one point, before
 * either is collected (finding F4). It is reached only when vanilla runs its scheduled-tick phase. With no field in
 * the level the handler is one null check.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelScheduledTickMixin implements ScheduledTickLevel {
    @Shadow
    private boolean handlingTick;

    @Shadow
    @Final
    private ObjectLinkedOpenHashSet<BlockEventData> blockEvents;

    @Shadow
    private boolean doBlockEvent(BlockEventData event) {
        throw new AssertionError("shadow");
    }

    @Shadow
    private void tickBlock(BlockPos pos, Block block) {
        throw new AssertionError("shadow");
    }

    @Shadow
    private void tickFluid(BlockPos pos, Fluid fluid) {
        throw new AssertionError("shadow");
    }

    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V",
                    ordinal = 0),
            require = 1,
            allow = 1)
    private void localtime$holdSlowEntries(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        ScheduledTickStepper stepper = ScheduledTickStepper.forLevel((ServerLevel) (Object) this);
        if (stepper != null) {
            stepper.holdSlowEntries();
        }
    }

    @Override
    public boolean localtime$handlingTick() {
        return this.handlingTick;
    }

    @Override
    public void localtime$setHandlingTick(boolean value) {
        this.handlingTick = value;
    }

    @Override
    public ObjectLinkedOpenHashSet<BlockEventData> localtime$blockEvents() {
        return this.blockEvents;
    }

    @Override
    public boolean localtime$doBlockEvent(BlockEventData event) {
        return this.doBlockEvent(event);
    }

    @Override
    public void localtime$tickBlock(BlockPos pos, Block block) {
        this.tickBlock(pos, block);
    }

    @Override
    public void localtime$tickFluid(BlockPos pos, Fluid fluid) {
        this.tickFluid(pos, fluid);
    }
}
