package localfieldtime.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localfieldtime.time.ClientRate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Scales the position interpolation length a living entity's handler starts with on the client by how often the
 * entity's tick is really called ({@link ClientRate#lerpStepsFor}). Both reads of the length in
 * {@code interpolateTo} are scaled, so its "no interpolation" test and the length it stores agree. Other entities'
 * handlers, and every server-level entity, keep vanilla's length.
 */
@Mixin(InterpolationHandler.class)
public abstract class InterpolationHandlerMixin {
    @Shadow
    @Final
    private Entity entity;

    @ModifyExpressionValue(method = "interpolateTo", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/entity/InterpolationHandler;interpolationSteps:I"), require = 2, allow = 2)
    private int localfieldtime$scaleLerpSteps(int steps) {
        Entity e = entity;
        return e instanceof LivingEntity && e.level().isClientSide() ? ClientRate.lerpStepsFor(e, steps) : steps;
    }
}
