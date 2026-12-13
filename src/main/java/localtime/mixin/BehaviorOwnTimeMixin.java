package localtime.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.OwnTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Unit W4d, rule E4 (revised): a behaviour's duration is counted on its owner's own time ({@link OwnTime}), and only its
 * duration: {@code start}, {@code checkExtraStartConditions}, {@code canStillUse}, {@code tick} and {@code stop} still
 * receive the world game time, so no own-time value reaches a behaviour's code or anything it writes.
 *
 * <ul>
 * <li>{@code tryStart}: right after {@code endTimestamp = gameTime + duration} is stored (the only {@code PUTFIELD} of
 * it in the method, javap of NeoForge 21.1.250, offset 57) the owner's offset is added, so the end is own time plus the
 * duration. {@code start} is called after that with the unchanged {@code gameTime}.</li>
 * <li>{@code tickOrStop}: the argument of its only {@code timedOut(J)Z} call (offset 2) becomes own time.</li>
 * </ul>
 * {@code endTimestamp} is private and read only by {@code timedOut}; {@code timedOut} is called only from
 * {@code tickOrStop}. The vanilla overrides of {@code timedOut} (CountDownCooldownTicks, FollowTemptation, JumpOnBed,
 * LookAndFollowTradingPlayerSink, SleepInBed) all return false without reading the time. Offset 0 (never in a field)
 * leaves everything exactly as vanilla.
 */
@Mixin(Behavior.class)
public abstract class BehaviorOwnTimeMixin {
    @Shadow
    private long endTimestamp;

    @Inject(
            method = "tryStart(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)Z",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/ai/behavior/Behavior;endTimestamp:J",
                    opcode = Opcodes.PUTFIELD,
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void localtime$endOnOwnTime(ServerLevel level, LivingEntity owner, long gameTime,
            CallbackInfoReturnable<Boolean> cir) {
        endTimestamp += OwnTime.offsetOf(owner);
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
}
