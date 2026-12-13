package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.OwnTime;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4d, rule E4: the three game-time reads of {@code Brain} that become a behaviour's {@code gameTime} (start,
 * tick or stop, and so its duration and time-out) read the brain owner's own time ({@link OwnTime}): the game time
 * plus the owner's offset, which is 0 for an entity that has never been inside a field. javap of NeoForge 21.1.250: each
 * method reads {@code getGameTime()} exactly once ({@code stopAll} through {@code Level}, the other two through
 * {@code ServerLevel}); {@code require = 1, allow = 1} each. {@code updateActivityFromSchedule} (day schedule) is not
 * touched (rule E6).
 *
 * <p>Priority 1100: Lithium ({@code ai.task.launch.BrainMixin}, priority 1000) {@code @Overwrite}s
 * {@code startEachNonRunningBehavior}, and Mixin lets an injector target a method merged by another mixin only if the
 * injecting mixin's priority is higher. Lithium's body keeps exactly one {@code ServerLevel.getGameTime()} read, stored
 * and passed to every {@code tryStart} (javap of lithium-neoforge 0.15.4+mc1.21.1), so the same hook applies there.
 * Without Lithium the priority changes nothing.
 */
@Mixin(value = Brain.class, priority = 1100)
public abstract class BrainOwnTimeMixin {
    @ModifyExpressionValue(
            method = "stopAll(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$stopAllOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity owner) {
        return OwnTime.of(owner, gameTime);
    }

    @ModifyExpressionValue(
            method = "startEachNonRunningBehavior(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$startOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }

    @ModifyExpressionValue(
            method = "tickEachRunningBehavior(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$tickOwnTime(long gameTime, @Local(argsOnly = true) LivingEntity entity) {
        return OwnTime.of(entity, gameTime);
    }
}
