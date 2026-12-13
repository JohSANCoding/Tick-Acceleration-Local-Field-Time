package localfieldtime.mixin.entity;

import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.time.OwnTime;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Hooks the three final entry points of {@code Behavior} ({@code tryStart}, {@code doStop}, {@code tickOrStop}) so a
 * stateful behaviour runs entirely on its owner's own time ({@link OwnTime}). Callers ({@code Brain},
 * {@code GateBehavior}) pass world time and are not touched, so every value is converted exactly once. Each method has
 * exactly one {@code long} argument.
 */
@Mixin(Behavior.class)
public abstract class BehaviorMixin {
    /** From the head on, so {@code endTimestamp} and {@code start} get own time. */
    @ModifyVariable(
            method = "tryStart(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)Z",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private long localfieldtime$startOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity owner) {
        return OwnTime.of(owner, gameTime);
    }

    /** From the head on, so {@code stop} gets own time whoever calls {@code doStop} (brain, gate, activity change). */
    @ModifyVariable(
            method = "doStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private long localfieldtime$stopOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }

    /**
     * The {@code timedOut}, {@code canStillUse} and {@code tick} calls in {@code tickOrStop} (one each) get own time.
     * Its {@code doStop} call is left raw on purpose: {@code doStop} converts its own argument.
     */
    @ModifyArg(
            method = "tickOrStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/behavior/Behavior;timedOut(J)Z"),
            index = 0,
            require = 1,
            allow = 1)
    private long localfieldtime$timedOutOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }

    @ModifyArg(
            method = "tickOrStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/Behavior;canStillUse("
                            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)Z"),
            index = 2,
            require = 1,
            allow = 1)
    private long localfieldtime$canStillUseOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }

    @ModifyArg(
            method = "tickOrStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/Behavior;tick("
                            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V"),
            index = 2,
            require = 1,
            allow = 1)
    private long localfieldtime$tickOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }
}
