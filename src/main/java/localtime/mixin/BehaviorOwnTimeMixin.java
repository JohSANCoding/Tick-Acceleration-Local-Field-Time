package localtime.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.OwnTime;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Unit W4d, rule E4 (third form): a stateful {@code Behavior} lives entirely on its owner's own time
 * ({@link OwnTime}): the {@code gameTime} it is given is converted once, at its three final entry points, so its
 * duration ({@code endTimestamp}, {@code timedOut}) and every private wait it keeps with that parameter run on the same
 * clock. Offset 0 (never in a field) leaves everything exactly as vanilla.
 *
 * <ul>
 * <li>{@code tryStart}: the {@code gameTime} argument is own time from the head on, so {@code endTimestamp} and
 * {@code start} get own time ({@code checkExtraStartConditions} takes no time).</li>
 * <li>{@code doStop}: the argument is own time from the head on, so {@code stop} gets own time, whoever calls
 * {@code doStop} (its own {@code tickOrStop}, {@code Brain.stopAll}, a {@code GateBehavior}, an activity change).</li>
 * <li>{@code tickOrStop}: the arguments of its {@code timedOut}, {@code canStillUse} and {@code tick} calls become own
 * time; its {@code doStop} call keeps the raw world value, which {@code doStop} converts itself, so nothing is
 * converted twice.</li>
 * </ul>
 * javap of NeoForge 21.1.250: each method has exactly one {@code long} argument and each of the three calls occurs once
 * in {@code tickOrStop} (offsets 2, 12, 22; the {@code doStop} call at 32 is left alone). All three methods are final.
 * Callers pass the world time ({@code Brain} and {@code GateBehavior} are not touched), so every value is converted
 * exactly once.
 */
@Mixin(Behavior.class)
public abstract class BehaviorOwnTimeMixin {
    @ModifyVariable(
            method = "tryStart(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)Z",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private long localtime$startOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity owner) {
        return OwnTime.of(owner, gameTime);
    }

    @ModifyVariable(
            method = "doStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1,
            allow = 1)
    private long localtime$stopOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }

    @ModifyArg(
            method = "tickOrStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/behavior/Behavior;timedOut(J)Z"),
            index = 0,
            require = 1,
            allow = 1)
    private long localtime$timedOutOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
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
    private long localtime$canStillUseOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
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
    private long localtime$tickOnOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }
}
