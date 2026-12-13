package localtime.mixin;

import localtime.step.BlockEntityStepper;
import localtime.step.TickerViews;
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
 * ({@code require = 1, allow = 1}). It also remembers the block entity of the last vanilla bound ticker, so a rebind
 * back from another mod's stand-in ticker (Lithium's sleeping block entities) is recognised as the same block entity
 * waking up rather than a new one.
 */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
public abstract class RebindableTickerMixin implements TickerViews.Wrapper {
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
}
