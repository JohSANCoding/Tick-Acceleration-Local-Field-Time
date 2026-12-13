package localtime.mixin.level;

import localtime.step.block.BlockEntityStepper;
import localtime.step.block.TickerViews;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W4a: the live ticking wrapper that {@code Level.blockEntityTickers} holds. Exposes the ticker it is bound to
 * ({@link TickerViews.Wrapper}) and reports rebinds to a different block entity, so the new block entity is treated
 * as a new ticker for the rest of the tick. The injector targets the head of {@code rebind}, which exists once
 * ({@code require = 1, allow = 1}). While the wrapper is bound to another mod's stand-in ticker (Lithium's sleeping
 * block entities) it remembers the block entity it had before, so the rebind back is recognised as the same block
 * entity waking up rather than a new one; the memory is cleared on that rebind. {@code rebind} itself is shadowed
 * (package-private in vanilla) only so GameTests can stand in for such a mod.
 */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
public abstract class RebindableTickingBlockEntityWrapperMixin implements TickerViews.Wrapper {
    @Shadow
    private TickingBlockEntity ticker;
    @Unique
    private BlockEntity localtime$lastBlockEntity;

    @Inject(
            method = "rebind(Lnet/minecraft/world/level/block/entity/TickingBlockEntity;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private void localtime$onRebind(TickingBlockEntity next, CallbackInfo ci) {
        BlockEntityStepper.onRebind((TickingBlockEntity) (Object) this, this.ticker, next);
    }

    @Override
    public TickingBlockEntity localtime$bound() {
        return this.ticker;
    }

    @Override
    public BlockEntity localtime$lastBlockEntity() {
        return this.localtime$lastBlockEntity;
    }

    @Override
    public void localtime$setLastBlockEntity(BlockEntity blockEntity) {
        this.localtime$lastBlockEntity = blockEntity;
    }

    @Shadow
    abstract void rebind(TickingBlockEntity next);

    @Override
    public void localtime$rebind(TickingBlockEntity next) {
        rebind(next);
    }
}
