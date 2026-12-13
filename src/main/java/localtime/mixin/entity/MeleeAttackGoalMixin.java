package localtime.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.OwnTime;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4d, rule E4: {@code MeleeAttackGoal.canUse} gates on {@code getGameTime() - lastCanUseCheck < 20}; that read
 * (and so the value stored in {@code lastCanUseCheck}) is the mob's own time ({@link OwnTime}), so the goal re-checks
 * after 20 of the mob's own steps. javap of NeoForge 21.1.250: {@code canUse} reads {@code Level.getGameTime()} once;
 * {@code require = 1, allow = 1}.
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
    private long localtime$canUseOwnTime(long gameTime) {
        return OwnTime.of(mob, gameTime);
    }
}
