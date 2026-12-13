package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.block.BlockStepContext;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the beacon's {@code getGameTime() % 80 == 0} pulse (base recount, effects, ambient
 * sound) in its ticker reads the stepped block entity's local time, so it pulses every 80 local steps. Without this a
 * beacon at 1/4x whose steps never fall on a multiple of 80 would never grant effects, and one at 4x would pulse four
 * times in one tick and then wait 80 ticks. Only the beacon taking the planned step sees local time; outside its own
 * planned step (including a call from another block entity's step) the value is vanilla's. The call occurs once in
 * {@code tick} (javap: offset 354); {@code require = 1, allow = 1}.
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
    private static long localtime$localTime(long gameTime, @Local(argsOnly = true) BeaconBlockEntity beacon) {
        return BlockStepContext.localGameTime(beacon, gameTime);
    }
}
