package localtime.mixin.entity;

import localtime.step.OwnTime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W4d, rules E1 and E3: every living entity's own-time offset ({@link OwnTime}), a plain field, 0 by default.
 * Saved under {@link OwnTime#NBT_KEY} only when it is not 0 and read back on load (an absent key reads as 0). Both
 * methods are declared once in {@code LivingEntity} (javap of NeoForge 21.1.250) and every subclass override calls
 * {@code super}; injected at their head.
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
