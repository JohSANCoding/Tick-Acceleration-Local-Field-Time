package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.LevelStepper;
import localtime.step.PistonPushClock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Audit 1: vanilla's per-tick piston push cap on local clocks (see {@link PistonPushClock}).
 *
 * <p>{@link #localtime$pushKey} modifies the only {@code Level.getGameTime()} read in
 * {@code Entity.limitPistonMovement} (javap: offset 17, one read in that method; {@code require = 1, allow = 1}). The
 * value is then compared with {@code pistonDeltasGameTime} and stored in it; that private field has no other use in
 * vanilla (declaration, this {@code !=} and this assignment). In a level without a stepper, in round one and on the
 * client the read is unchanged. No allocation.
 */
@Mixin(Entity.class)
public abstract class EntityPistonPushMixin {
    @ModifyExpressionValue(
            method = "limitPistonMovement(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$pushKey(long gameTime) {
        return ((Entity) (Object) this).level() instanceof ServerLevel level
                ? PistonPushClock.key(gameTime, LevelStepper.runningRound(level))
                : gameTime;
    }
}
