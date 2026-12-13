package localfieldtime.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localfieldtime.client.entity.EntityClock;
import localfieldtime.client.entity.EntityPresentation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Wraps the only call of the private {@code extractEntity} in {@code LevelRenderer.extractVisibleEntities}. For an
 * entity whose root is governed at a slow rate the state is extracted with the clock's partial tick, and for a root
 * in lead mode the extracted position is moved by the drawn shift ({@link EntityPresentation#shiftDrawnPosition}).
 * Client only.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @WrapOperation(
            method = "extractVisibleEntities",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;extractEntity("
                            + "Lnet/minecraft/world/entity/Entity;F)"
                            + "Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"),
            require = 1,
            allow = 1)
    private EntityRenderState localfieldtime$drawGoverned(LevelRenderer renderer, Entity entity, float partialTick,
            Operation<EntityRenderState> original) {
        EntityClock clock = EntityPresentation.drawingClock(entity);
        if (clock == null) {
            return original.call(renderer, entity, partialTick);
        }
        EntityRenderState state = original.call(renderer, entity, clock.partialTick(partialTick));
        if (!entity.isPassenger()) {
            EntityPresentation.shiftDrawnPosition(state, clock, partialTick);
        }
        return state;
    }
}
