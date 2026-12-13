package localtime.mixin.block;

import localtime.time.BlockOwnTime;
import localtime.time.OwnClock;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Holds a trial spawner's own-time offset ({@link BlockOwnTime}) and saves it in NBT under {@link BlockOwnTime#TAG},
 * only when it is not 0; hooks the tails of {@code saveAdditional} and {@code loadAdditional}. The client update tag
 * comes from {@code TrialSpawnerData.getUpdateTag}, not {@code saveAdditional}, so the offset is not sent.
 */
@Mixin(TrialSpawnerBlockEntity.class)
public abstract class TrialSpawnerBlockEntityMixin implements OwnClock.Holder {
    @Unique
    private long localtime$timeOffset;
    @Unique
    private long localtime$lastCallTime = Long.MIN_VALUE;

    @Override
    public long localtime$timeOffset() {
        return localtime$timeOffset;
    }

    @Override
    public void localtime$setTimeOffset(long offset) {
        localtime$timeOffset = offset;
    }

    @Override
    public long localtime$lastCallTime() {
        return localtime$lastCallTime;
    }

    @Override
    public void localtime$setLastCallTime(long gameTime) {
        localtime$lastCallTime = gameTime;
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void localtime$saveOffset(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        BlockOwnTime.save(this, tag);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void localtime$loadOffset(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        BlockOwnTime.load(this, tag);
    }
}
