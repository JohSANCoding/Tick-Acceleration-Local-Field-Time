package localfieldtime.mixin.level;

import java.util.Map;
import localfieldtime.step.block.TickerViews;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Exposes a chunk's live ticking wrapper per position and vanilla's package-private {@code isTicking(BlockPos)}
 * ({@link TickerViews.ChunkTickers}). No injectors.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin implements TickerViews.ChunkTickers {
    @Shadow
    @Final
    private Map<BlockPos, ?> tickersInLevel;

    @Shadow
    abstract boolean isTicking(BlockPos pos);

    @Override
    public Map<BlockPos, ?> localfieldtime$tickersInLevel() {
        return this.tickersInLevel;
    }

    @Override
    public boolean localfieldtime$isTicking(BlockPos pos) {
        return this.isTicking(pos);
    }
}
