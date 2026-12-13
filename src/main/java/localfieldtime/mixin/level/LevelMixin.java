package localfieldtime.mixin.level;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import localfieldtime.step.block.BlockEntityStepper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks {@code Level.tickBlockEntities} for round one of block-entity stepping, and {@code addBlockEntityTicker} to
 * track tickers added mid-tick. {@code Level} is shared with the client; every hook does nothing unless
 * {@link BlockEntityStepper#forLevel} finds a server level with a stepper.
 */
@Mixin(Level.class)
public abstract class LevelMixin {
    @Unique
    private BlockEntityStepper localfieldtime$roundOneStepper;

    /** Head: looks up the stepper once per call, so the per-ticker hook is one field read and a null check. */
    @Inject(method = "tickBlockEntities()V", at = @At("HEAD"), require = 1, allow = 1)
    private void localfieldtime$beginBlockEntities(CallbackInfo ci) {
        BlockEntityStepper stepper = BlockEntityStepper.forLevel((Level) (Object) this);
        this.localfieldtime$roundOneStepper = stepper;
        if (stepper != null) {
            stepper.beginRoundOne(); // tickers added from now on miss round one
        }
    }

    /**
     * The only {@code TickingBlockEntity.tick()} call in the loop, after vanilla's removal and
     * {@code shouldTickBlocksAt} checks. A condition, not a redirect, so other mods' wrappers of the call still apply.
     */
    @WrapWithCondition(
            method = "tickBlockEntities()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"),
            require = 1,
            allow = 1)
    private boolean localfieldtime$roundOne(TickingBlockEntity ticker) {
        BlockEntityStepper stepper = this.localfieldtime$roundOneStepper;
        return stepper == null || stepper.roundOne(ticker);
    }

    @Inject(method = "tickBlockEntities()V", at = @At("TAIL"), require = 1, allow = 1)
    private void localfieldtime$endBlockEntities(CallbackInfo ci) {
        BlockEntityStepper stepper = this.localfieldtime$roundOneStepper;
        if (stepper != null) {
            this.localfieldtime$roundOneStepper = null;
            stepper.endRoundOne();
        }
    }

    /** Records tickers added during the current tick; they take no extra steps until the next one. */
    @Inject(
            method = "addBlockEntityTicker(Lnet/minecraft/world/level/block/entity/TickingBlockEntity;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private void localfieldtime$tickerAdded(TickingBlockEntity ticker, CallbackInfo ci) {
        BlockEntityStepper.onTickerAdded((Level) (Object) this, ticker);
    }
}
