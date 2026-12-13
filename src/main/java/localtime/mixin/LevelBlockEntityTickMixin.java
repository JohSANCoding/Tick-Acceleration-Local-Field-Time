package localtime.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import localtime.step.BlockEntityStepper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W4a's hooks in {@code Level}: round one of block-entity stepping and new-ticker tracking. {@code Level} is shared
 * with the client level; every hook does nothing unless {@link BlockEntityStepper#forLevel} finds a server level with a
 * stepper. Every injector is {@code require = 1, allow = 1} on a target that occurs exactly once in NeoForge 21.1.250
 * (confirmed with {@code javap -c}), so a missing or duplicated target fails at startup.
 *
 * <ol>
 * <li>{@link #localtime$beginBlockEntities}, at the head of {@code tickBlockEntities()}: looks up the level's stepper
 * once per call. With none, the two per-ticker hooks below cost one field read and a null check each.</li>
 * <li>{@link #localtime$roundOne}: conditions vanilla's own {@code TickingBlockEntity.tick()} call in the ticker loop
 * (the only call to it in that method). It runs after vanilla's {@code isRemoved()} removal, its
 * {@code runsNormally()} and its {@code shouldTickBlocksAt} checks, and the call itself, with everything NeoForge
 * patches into the bound ticker, stays vanilla's. A condition rather than a redirect, so other mods' wrappers of the
 * same call still apply.</li>
 * <li>{@link #localtime$endBlockEntities}, at the tail: clears the per-call state.</li>
 * <li>{@link #localtime$tickerAdded}, at the head of {@code addBlockEntityTicker}: records tickers added during the
 * current tick, which take no extra steps until the next one.</li>
 * </ol>
 */
@Mixin(Level.class)
public abstract class LevelBlockEntityTickMixin {
    @Unique
    private BlockEntityStepper localtime$roundOneStepper;

    @Inject(method = "tickBlockEntities()V", at = @At("HEAD"), require = 1, allow = 1)
    private void localtime$beginBlockEntities(CallbackInfo ci) {
        BlockEntityStepper stepper = BlockEntityStepper.forLevel((Level) (Object) this);
        this.localtime$roundOneStepper = stepper;
        if (stepper != null) {
            stepper.beginRoundOne(); // W4c, S10: tickers added from now on miss round one
        }
    }

    @WrapWithCondition(
            method = "tickBlockEntities()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"),
            require = 1,
            allow = 1)
    private boolean localtime$roundOne(TickingBlockEntity ticker) {
        BlockEntityStepper stepper = this.localtime$roundOneStepper;
        return stepper == null || stepper.roundOne(ticker);
    }

    @Inject(method = "tickBlockEntities()V", at = @At("TAIL"), require = 1, allow = 1)
    private void localtime$endBlockEntities(CallbackInfo ci) {
        BlockEntityStepper stepper = this.localtime$roundOneStepper;
        if (stepper != null) {
            this.localtime$roundOneStepper = null;
            stepper.endRoundOne();
        }
    }

    @Inject(
            method = "addBlockEntityTicker(Lnet/minecraft/world/level/block/entity/TickingBlockEntity;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private void localtime$tickerAdded(TickingBlockEntity ticker, CallbackInfo ci) {
        BlockEntityStepper.onTickerAdded((Level) (Object) this, ticker);
    }
}
