package localfieldtime.mixin.level;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.util.function.BooleanSupplier;
import localfieldtime.step.world.ScheduledTickLevel;
import localfieldtime.step.world.ScheduledTickStepper;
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
 * Hooks {@code ServerLevel.tick} to hold slow fields' scheduled ticks, and exposes vanilla's private
 * {@code handlingTick}, block-event set and per-entry runners ({@link ScheduledTickLevel}).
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

    /**
     * Before the first of the two {@code LevelTicks.tick} calls (ordinal 0, the block queue; the fluid queue is
     * second), so the hold reaches both queues before either is collected. Runs only in vanilla's scheduled-tick phase.
     */
    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V",
                    ordinal = 0),
            require = 1,
            allow = 1)
    private void localfieldtime$holdSlowEntries(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        ScheduledTickStepper stepper = ScheduledTickStepper.forLevel((ServerLevel) (Object) this);
        if (stepper != null) {
            stepper.holdSlowEntries();
        }
    }

    @Override
    public boolean localfieldtime$handlingTick() {
        return this.handlingTick;
    }

    @Override
    public void localfieldtime$setHandlingTick(boolean value) {
        this.handlingTick = value;
    }

    @Override
    public ObjectLinkedOpenHashSet<BlockEventData> localfieldtime$blockEvents() {
        return this.blockEvents;
    }

    @Override
    public boolean localfieldtime$doBlockEvent(BlockEventData event) {
        return this.doBlockEvent(event);
    }

    @Override
    public void localfieldtime$tickBlock(BlockPos pos, Block block) {
        this.tickBlock(pos, block);
    }

    @Override
    public void localfieldtime$tickFluid(BlockPos pos, Fluid fluid) {
        this.tickFluid(pos, fluid);
    }
}
