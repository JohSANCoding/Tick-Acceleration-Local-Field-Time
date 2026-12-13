package localfieldtime.mixin.entity;

import localfieldtime.time.ClientRate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Hooks the {@code int} argument of {@code LivingEntity.lerpTo} and {@code lerpHeadTo} (the only one in each) so, on
 * the client, interpolation lengths are scaled by how often the entity's tick is really called
 * ({@link ClientRate#lerpStepsFor}). A common mixin that touches only client-level entities and reads only the plain
 * {@link ClientRate}, so a dedicated server loads nothing client-only. {@code Shulker} overrides {@code lerpTo} without
 * calling it and keeps vanilla's length.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityLerpMixin {
    @ModifyVariable(method = "lerpTo(DDDFFI)V", at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private int localfieldtime$scaleLerpSteps(int steps) {
        return ((Entity) (Object) this).level().isClientSide ? ClientRate.lerpStepsFor(this, steps) : steps;
    }

    @ModifyVariable(method = "lerpHeadTo(FI)V", at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private int localfieldtime$scaleLerpHeadSteps(int steps) {
        return ((Entity) (Object) this).level().isClientSide ? ClientRate.lerpStepsFor(this, steps) : steps;
    }
}
