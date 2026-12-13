package localfieldtime.mixin.level;

import localfieldtime.step.block.BlockEntityStepper;
import localfieldtime.step.block.TickerViews;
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
 * not a new ticker. The private {@code rebind} is shadowed only so GameTests can stand in for such a mod.
 */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
public abstract class RebindableTickingBlockEntityWrapperMixin implements TickerViews.Wrapper {
    @Shadow
    private TickingBlockEntity ticker;
    @Unique
    private BlockEntity localfieldtime$lastBlockEntity;

    @Inject(
            method = "rebind(Lnet/minecraft/world/level/block/entity/TickingBlockEntity;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private void localfieldtime$onRebind(TickingBlockEntity next, CallbackInfo ci) {
        BlockEntityStepper.onRebind((TickingBlockEntity) (Object) this, this.ticker, next);
    }

    @Override
    public TickingBlockEntity localfieldtime$bound() {
        return this.ticker;
    }

    @Override
    public BlockEntity localfieldtime$lastBlockEntity() {
        return this.localfieldtime$lastBlockEntity;
    }

    @Override
    public void localfieldtime$setLastBlockEntity(BlockEntity blockEntity) {
        this.localfieldtime$lastBlockEntity = blockEntity;
    }

    @Shadow
    private void rebind(TickingBlockEntity next) {
        throw new AssertionError("shadow");
    }

    @Override
    public void localfieldtime$rebind(TickingBlockEntity next) {
        rebind(next);
    }
}
