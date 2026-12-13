package localfieldtime.mixin.block;

import localfieldtime.time.BlockOwnTime;
import localfieldtime.time.OwnClock;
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
    private long localfieldtime$timeOffset;
    @Unique
    private long localfieldtime$lastCallTime = Long.MIN_VALUE;

    @Override
    public long localfieldtime$timeOffset() {
        return localfieldtime$timeOffset;
    }

    @Override
    public void localfieldtime$setTimeOffset(long offset) {
        localfieldtime$timeOffset = offset;
    }

    @Override
    public long localfieldtime$lastCallTime() {
        return localfieldtime$lastCallTime;
    }

    @Override
    public void localfieldtime$setLastCallTime(long gameTime) {
        localfieldtime$lastCallTime = gameTime;
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void localfieldtime$saveOffset(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        BlockOwnTime.save(this, tag);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void localfieldtime$loadOffset(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        BlockOwnTime.load(this, tag);
    }
}
