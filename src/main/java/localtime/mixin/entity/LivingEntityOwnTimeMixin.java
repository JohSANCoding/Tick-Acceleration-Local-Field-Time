package localtime.mixin.entity;

import localtime.time.OwnTime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Holds every living entity's own-time offset ({@link OwnTime}), 0 by default, and saves it under
 * {@link OwnTime#NBT_KEY} only when it is not 0 (an absent key reads as 0). Hooks the heads of
 * {@code addAdditionalSaveData} and {@code readAdditionalSaveData}, which every subclass override calls through
 * {@code super}.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityOwnTimeMixin implements OwnTime {
    @Unique
    private long localtime$timeOffset;

    @Override
    public long localtime$timeOffset() {
        return localtime$timeOffset;
    }

    @Override
    public void localtime$setTimeOffset(long offset) {
        localtime$timeOffset = offset;
    }

    @Inject(method = "addAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("HEAD"), require = 1, allow = 1)
    private void localtime$saveTimeOffset(CompoundTag tag, CallbackInfo ci) {
        if (localtime$timeOffset != 0L) {
            tag.putLong(OwnTime.NBT_KEY, localtime$timeOffset);
        }
    }

    @Inject(method = "readAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("HEAD"), require = 1, allow = 1)
    private void localtime$loadTimeOffset(CompoundTag tag, CallbackInfo ci) {
        localtime$timeOffset = tag.contains(OwnTime.NBT_KEY, Tag.TAG_LONG) ? tag.getLong(OwnTime.NBT_KEY) : 0L;
    }
}
