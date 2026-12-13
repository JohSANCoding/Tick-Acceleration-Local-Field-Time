package localtime.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import localtime.client.entity.EntityClock;
import localtime.client.entity.EntityPresentation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W6a, hook H2 (rule C4): the single call of the private {@code renderEntity(Entity, double, double, double,
 * float, PoseStack, MultiBufferSource)} in {@code renderLevel} (javap of NeoForge 21.1.250: offset 1204, the only call
 * in the class). For an entity whose root is governed at a slow rate, the partial tick is replaced and, for a root in
 * lead mode, the camera position is moved against the drawn shift ({@code renderEntity} subtracts the camera position
 * from the entity position). Everything else is passed through. Client only (listed under {@code "client"}).
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @WrapOperation(
            method = "renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;"
                    + "Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;"
                    + "Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;"
                            + "DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"),
            require = 1,
            allow = 1)
    private void localtime$drawGoverned(LevelRenderer renderer, Entity entity, double camX, double camY, double camZ,
            float partialTick, PoseStack poseStack, MultiBufferSource buffers, Operation<Void> original) {
        EntityClock clock = EntityPresentation.drawingClock(entity);
        if (clock == null) {
            original.call(renderer, entity, camX, camY, camZ, partialTick, poseStack, buffers);
        } else if (entity.isPassenger()) {
            original.call(renderer, entity, camX, camY, camZ, clock.partialTick(partialTick), poseStack, buffers);
        } else {
            original.call(renderer, entity, clock.cameraX(camX, partialTick), clock.cameraY(camY, partialTick),
                    clock.cameraZ(camZ, partialTick), clock.partialTick(partialTick), poseStack, buffers);
        }
    }
}
