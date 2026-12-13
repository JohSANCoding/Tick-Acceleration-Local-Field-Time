package localfieldtime.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localfieldtime.step.LevelStepper;
import localfieldtime.time.PistonPushClock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks {@code Entity.limitPistonMovement} so vanilla's per-tick piston push cap applies per round
 * ({@link PistonPushClock}). Targets the method's only {@code Level.getGameTime()} read; the value is only compared
 * with and stored in the private {@code pistonDeltasGameTime}, which has no other use in vanilla. Unchanged in round
 * one, without a stepper and on the client.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @ModifyExpressionValue(
            method = "limitPistonMovement(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localfieldtime$pushKey(long gameTime) {
        return ((Entity) (Object) this).level() instanceof ServerLevel level
                ? PistonPushClock.key(gameTime, LevelStepper.runningRound(level))
                : gameTime;
    }
}
