package localtime.mixin.level;

import java.util.Map;
import localtime.step.block.TickerViews;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Unit W4a: exposes a chunk's live ticking wrapper per position and vanilla's package-private
 * {@code isTicking(BlockPos)} ({@link TickerViews.ChunkTickers}; javap: {@code boolean isTicking(BlockPos)}, one
 * method). No injectors.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin implements TickerViews.ChunkTickers {
    @Shadow
    @Final
    private Map<BlockPos, ?> tickersInLevel;

    @Shadow
    abstract boolean isTicking(BlockPos pos);

    @Override
    public Map<BlockPos, ?> localtime$tickersInLevel() {
        return this.tickersInLevel;
    }

    @Override
    public boolean localtime$isTicking(BlockPos pos) {
        return this.isTicking(pos);
    }
}
