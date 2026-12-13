package localfieldtime.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localfieldtime.time.OwnTime;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks the only {@code Level.getGameTime()} read in {@code MeleeAttackGoal.canUse}, which gates on
 * {@code time - lastCanUseCheck < 20}: it reads the mob's own time ({@link OwnTime}), so the goal re-checks after 20
 * of the mob's own steps.
 */
@Mixin(MeleeAttackGoal.class)
public abstract class MeleeAttackGoalMixin {
    @Shadow
    @Final
    protected PathfinderMob mob;

    @ModifyExpressionValue(
            method = "canUse()Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localfieldtime$canUseOwnTime(long gameTime) {
        return OwnTime.of(mob, gameTime);
    }
}
