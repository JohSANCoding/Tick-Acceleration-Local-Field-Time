package localfieldtime.mixin.level;

import localfieldtime.step.block.TickerViews;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes the block entity of a chunk's bound ticker ({@link TickerViews.Bound}). No injectors. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class BoundTickingBlockEntityMixin implements TickerViews.Bound {
    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Override
    public BlockEntity localfieldtime$blockEntity() {
        return this.blockEntity;
    }
}
