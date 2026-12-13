package localfieldtime.mixin.entity;

import localfieldtime.time.ClientRate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Hooks the {@code int} argument of {@code LivingEntity.lerpHeadTo} so, on the client, the head's interpolation
 * length is scaled by how often the entity's tick is really called ({@link ClientRate#lerpStepsFor}). The position
 * length is scaled in {@link InterpolationHandlerMixin}. A common mixin that touches only client-level entities and
 * reads only the plain {@link ClientRate}, so a dedicated server loads nothing client-only.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityLerpMixin {
    @ModifyVariable(method = "lerpHeadTo(FI)V", at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private int localfieldtime$scaleLerpHeadSteps(int steps) {
        return ((Entity) (Object) this).level().isClientSide() ? ClientRate.lerpStepsFor(this, steps) : steps;
    }
}
