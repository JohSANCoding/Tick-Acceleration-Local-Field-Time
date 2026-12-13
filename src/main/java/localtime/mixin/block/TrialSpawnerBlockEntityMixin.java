package localtime.mixin.block;

import localtime.step.BlockOwnTime;
import localtime.step.OwnClock;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W4e, rule T1: a trial spawner's own-time offset ({@link BlockOwnTime}), saved in its NBT under {@link BlockOwnTime#TAG}
 * only when it is not 0 and read back on load. {@code saveAdditional} and {@code loadAdditional} are declared once in
 * {@code TrialSpawnerBlockEntity}; each injector is at their tail, {@code require = 1, allow = 1}. The update tag sent
 * to clients is built by {@code TrialSpawnerData.getUpdateTag}, not by {@code saveAdditional}, so the offset is not sent.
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
