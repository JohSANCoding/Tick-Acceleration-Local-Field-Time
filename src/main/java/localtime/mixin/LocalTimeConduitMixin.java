package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.BlockEntityStepper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the conduit's server ticker reads the game time once and uses it for its
 * {@code % 40} pulse (frame check, effects, attack) and {@code % 80} ambient sound. That read becomes the stepped block
 * entity's local time, for the same reason as the beacon. Outside a planned step the value is vanilla's. The call
 * occurs once in {@code serverTick} (javap: offset 11); {@code require = 1, allow = 1}.
 */
@Mixin(ConduitBlockEntity.class)
public abstract class LocalTimeConduitMixin {
    @ModifyExpressionValue(
            method = "serverTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localtime$localTime(long gameTime, @Local(argsOnly = true) Level level) {
        return BlockEntityStepper.localGameTime(level, gameTime);
    }
}
