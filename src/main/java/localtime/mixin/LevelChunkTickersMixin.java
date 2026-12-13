package localtime.mixin;

import java.util.Map;
import localtime.step.TickerViews;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Unit W4a: exposes a chunk's live ticking wrapper per position ({@link TickerViews.ChunkTickers}). No injectors. */
@Mixin(LevelChunk.class)
public abstract class LevelChunkTickersMixin implements TickerViews.ChunkTickers {
    @Shadow
    @Final
    private Map<BlockPos, ?> tickersInLevel;

    @Override
    public Map<BlockPos, ?> localtime$tickersInLevel() {
        return this.tickersInLevel;
    }
}
