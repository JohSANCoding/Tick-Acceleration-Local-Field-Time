package localfieldtime.mixin.entity;

import localfieldtime.time.OwnTime;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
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
    private long localfieldtime$timeOffset;

    @Override
    public long localfieldtime$timeOffset() {
        return localfieldtime$timeOffset;
    }

    @Override
    public void localfieldtime$setTimeOffset(long offset) {
        localfieldtime$timeOffset = offset;
    }

    @Inject(method = "addAdditionalSaveData(Lnet/minecraft/world/level/storage/ValueOutput;)V", at = @At("HEAD"),
            require = 1, allow = 1)
    private void localfieldtime$saveTimeOffset(ValueOutput output, CallbackInfo ci) {
        if (localfieldtime$timeOffset != 0L) {
            output.putLong(OwnTime.NBT_KEY, localfieldtime$timeOffset);
        }
    }

    @Inject(method = "readAdditionalSaveData(Lnet/minecraft/world/level/storage/ValueInput;)V", at = @At("HEAD"),
            require = 1, allow = 1)
    private void localfieldtime$loadTimeOffset(ValueInput input, CallbackInfo ci) {
        localfieldtime$timeOffset = OwnTime.read(input);
    }
}
