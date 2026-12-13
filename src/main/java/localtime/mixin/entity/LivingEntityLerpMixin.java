package localtime.mixin.entity;

import localtime.clock.ClientRate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Unit W3b, rule C3: on the game client, the interpolation lengths a living entity is given
 * ({@code LivingEntity.lerpTo(DDDFFI)V}, last argument stored in {@code lerpSteps}; {@code lerpHeadTo(FI)V}, last
 * argument stored in {@code lerpHeadSteps}; javap of NeoForge 21.1.250, each method has exactly one {@code int}
 * argument) are scaled by how often that entity's tick is actually called: {@code min(entityRate, clientRate) / 4},
 * {@code clientRate} for an entity that is never governed, rounded, at least 1 ({@link ClientRate#lerpStepsFor}). So a
 * final position packet is consumed over about the same real time as in vanilla (3 calls at 20 a second).
 *
 * <p>A common mixin (listed under {@code "mixins"}) because {@code LivingEntity} is a common class; it touches only an
 * entity of a client level and reads only {@link ClientRate}, a plain class outside {@code localtime.client}, whose
 * per-entity rule is registered by client code; nothing client-only is loaded on a dedicated server. Subclasses that
 * override {@code lerpTo} without calling it (in 1.21.1 among living entities only {@code Shulker}) keep vanilla's
 * length.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityLerpMixin {
    @ModifyVariable(method = "lerpTo(DDDFFI)V", at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private int localtime$scaleLerpSteps(int steps) {
        return ((Entity) (Object) this).level().isClientSide ? ClientRate.lerpStepsFor(this, steps) : steps;
    }

    @ModifyVariable(method = "lerpHeadTo(FI)V", at = @At("HEAD"), argsOnly = true, require = 1, allow = 1)
    private int localtime$scaleLerpHeadSteps(int steps) {
        return ((Entity) (Object) this).level().isClientSide ? ClientRate.lerpStepsFor(this, steps) : steps;
    }
}
