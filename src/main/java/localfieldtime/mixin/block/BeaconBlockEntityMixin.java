package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.step.block.BlockStepContext;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks {@code BeaconBlockEntity.tick} so its {@code getGameTime() % 80} pulse (base recount, effects, sound) reads
 * the stepped beacon's local time and pulses every 80 local steps. Only the beacon taking its own planned step sees
 * local time; any other caller gets vanilla's value. Targets the only {@code getGameTime()} call in {@code tick}.
 */
@Mixin(BeaconBlockEntity.class)
public abstract class BeaconBlockEntityMixin {
    @ModifyExpressionValue(
            method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/BeaconBlockEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localfieldtime$localTime(long gameTime, @Local(argsOnly = true) BeaconBlockEntity beacon) {
        return BlockStepContext.localGameTime(beacon, gameTime);
    }
}
