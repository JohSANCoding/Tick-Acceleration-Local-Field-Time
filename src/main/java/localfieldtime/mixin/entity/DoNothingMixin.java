package localfieldtime.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.time.OwnTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.DoNothing;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hooks {@code DoNothing}, which implements {@code BehaviorControl} itself, so its idle pause counts the owner's own
 * time ({@link OwnTime}) as for {@code Behavior}. The only write of {@code endTimestamp} (in {@code tryStart}) is
 * raised by the offset; the only read (in {@code tickOrStop}, {@code gameTime > endTimestamp}) is lowered by it.
 */
@Mixin(DoNothing.class)
public abstract class DoNothingMixin {
    @Shadow
    private long endTimestamp;

    @Inject(
            method = "tryStart(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)Z",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/ai/behavior/DoNothing;endTimestamp:J",
                    opcode = Opcodes.PUTFIELD,
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void localfieldtime$endOnOwnTime(ServerLevel level, LivingEntity owner, long gameTime,
            CallbackInfoReturnable<Boolean> cir) {
        endTimestamp += OwnTime.offsetOf(owner);
    }

    @ModifyExpressionValue(
            method = "tickOrStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/ai/behavior/DoNothing;endTimestamp:J",
                    opcode = Opcodes.GETFIELD),
            require = 1,
            allow = 1)
    private long localfieldtime$endSeenFromWorldTime(long end, @Local(argsOnly = true) LivingEntity entity) {
        // gameTime > end - offset  <=>  gameTime + offset > end (own time against the own-time end)
        return end - OwnTime.offsetOf(entity);
    }
}
