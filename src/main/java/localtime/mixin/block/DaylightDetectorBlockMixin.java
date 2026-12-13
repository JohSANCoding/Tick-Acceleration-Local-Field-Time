package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.block.BlockStepContext;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the daylight detector's ticker ({@code DaylightDetectorBlock.tickEntity}) refreshes
 * its signal when {@code getGameTime() % 20 == 0}. That read becomes the stepped block entity's local time, so the
 * detector refreshes every 20 local steps; otherwise one at 1/4x could stop refreshing for good. Only the detector
 * taking the planned step sees local time; outside its own planned step the value is vanilla's. The call occurs once in {@code tickEntity} (javap: offset 1); {@code require = 1, allow = 1}.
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
    private static long localtime$localTime(long gameTime,
            @Local(argsOnly = true) DaylightDetectorBlockEntity detector) {
        return BlockStepContext.localGameTime(detector, gameTime);
    }
}
