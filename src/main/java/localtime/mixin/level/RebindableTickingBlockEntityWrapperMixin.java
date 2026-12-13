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
 * Hooks the live ticking wrapper held in {@code Level.blockEntityTickers}: exposes its bound ticker
 * ({@link TickerViews.Wrapper}) and reports rebinds from the head of {@code rebind}. While bound to another mod's
 * stand-in (Lithium's sleeping block entities) it remembers its former block entity, so the rebind back is a wake-up,
 * not a new ticker. The package-private {@code rebind} is shadowed only so GameTests can stand in for such a mod.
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
