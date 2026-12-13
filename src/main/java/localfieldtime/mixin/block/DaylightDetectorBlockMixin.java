package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.step.block.BlockStepContext;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks the daylight detector's ticker {@code DaylightDetectorBlock.tickEntity}, whose {@code getGameTime() % 20}
 * refresh then reads the stepped detector's local time; at 1/4x it could otherwise stop refreshing for good. Only the
 * detector taking its own planned step sees local time. Targets the only {@code getGameTime()} call in the method.
 */
@Mixin(DaylightDetectorBlock.class)
public abstract class DaylightDetectorBlockMixin {
    @ModifyExpressionValue(
            method = "tickEntity(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/DaylightDetectorBlockEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localfieldtime$localTime(long gameTime,
            @Local(argsOnly = true) DaylightDetectorBlockEntity detector) {
        return BlockStepContext.localGameTime(detector, gameTime);
    }
}
