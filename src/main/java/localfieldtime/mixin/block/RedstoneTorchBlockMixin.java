package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import localfieldtime.step.world.TorchBurnout;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks {@code RedstoneTorchBlock} so burnout is counted on the field's local steps: a torch inside a field uses a
 * toggle list per field owner, apart from vanilla's level-wide list ({@link TorchBurnout}); every other torch is
 * vanilla. Each target is the only such call in its method: {@code Map.get} and {@code ServerLevel.getGameTime} in
 * {@code tick}, {@code Map.computeIfAbsent} and {@code Level.getGameTime} in the static {@code isToggledTooFrequently}.
 */
@Mixin(RedstoneTorchBlock.class)
public abstract class RedstoneTorchBlockMixin {
    @WrapOperation(
            method = "tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 1,
            allow = 1)
    private Object localfieldtime$fieldTogglesInTick(Map<?, ?> map, Object key, Operation<Object> original,
            @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) BlockPos pos) {
        List<RedstoneTorchBlock.Toggle> list = TorchBurnout.torchToggles(level, pos);
        return list != null ? list : original.call(map, key);
    }

    @WrapOperation(
            method = "tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localfieldtime$fieldTimeInTick(ServerLevel level, Operation<Long> original,
            @Local(argsOnly = true) BlockPos pos) {
        return TorchBurnout.torchTime(level, pos, original.call(level));
    }

    @WrapOperation(
            method = "isToggledTooFrequently(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
            require = 1,
            allow = 1)
    private static Object localfieldtime$fieldToggles(Map<?, ?> map, Object key, Function<?, ?> mapping,
            Operation<Object> original, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
        List<RedstoneTorchBlock.Toggle> list = TorchBurnout.torchToggles(level, pos);
        return list != null ? list : original.call(map, key, mapping);
    }

    @WrapOperation(
            method = "isToggledTooFrequently(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localfieldtime$fieldTime(Level level, Operation<Long> original,
            @Local(argsOnly = true) BlockPos pos) {
        return TorchBurnout.torchTime(level, pos, original.call(level));
    }
}
