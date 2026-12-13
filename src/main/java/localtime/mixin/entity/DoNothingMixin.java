package localtime.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.OwnTime;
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
 * Unit W4d, rule E4 (revised): {@code DoNothing} implements {@code BehaviorControl} itself with its own
 * {@code endTimestamp}; its idle pause is counted on the owner's own time ({@link OwnTime}) as for {@code Behavior}.
 * javap of NeoForge 21.1.250: {@code tryStart} stores {@code endTimestamp} once (offset 40); {@code tickOrStop} reads
 * it once (offset 2) in {@code gameTime > endTimestamp}, with no method call to adapt, so that read is lowered by the
 * offset (the same comparison as own time against the stored end). {@code doStop} still receives the unchanged
 * {@code gameTime}.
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
    private void localtime$endOnOwnTime(ServerLevel level, LivingEntity owner, long gameTime,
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
    private long localtime$endSeenFromWorldTime(long end, @Local(argsOnly = true) LivingEntity entity) {
        // gameTime > end - offset  <=>  gameTime + offset > end (own time against the own-time end)
        return end - OwnTime.offsetOf(entity);
    }
}
