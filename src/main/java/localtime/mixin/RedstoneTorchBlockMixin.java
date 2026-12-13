package localtime.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import localtime.step.ScheduledTickStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4c, rule S11: redstone torch burnout counted on the field's local time. For a torch at a position inside a
 * field, the "toggled too often" memory is a list per field owner, kept apart from vanilla's level-wide list, and its
 * times are that field's local steps ({@link ScheduledTickStepper#torchToggles}, {@link ScheduledTickStepper#torchTime});
 * every other torch is vanilla. Each target occurs once in its method in NeoForge 21.1.250 (javap): in
 * {@code tick(BlockState, ServerLevel, BlockPos, RandomSource)}, {@code Map.get} (bytecode 13) and
 * {@code ServerLevel.getGameTime} (39); in the static {@code isToggledTooFrequently(Level, BlockPos, boolean)},
 * {@code Map.computeIfAbsent} (9) and {@code Level.getGameTime} (32). All are {@code require = 1, allow = 1}. With no
 * field in the level each handler is a null check before vanilla's call.
 */
@Mixin(RedstoneTorchBlock.class)
public abstract class RedstoneTorchBlockMixin {
    @WrapOperation(
            method = "tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 1,
            allow = 1)
    private Object localtime$fieldTogglesInTick(Map<?, ?> map, Object key, Operation<Object> original,
            @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) BlockPos pos) {
        List<RedstoneTorchBlock.Toggle> list = ScheduledTickStepper.torchToggles(level, pos);
        return list != null ? list : original.call(map, key);
    }

    @WrapOperation(
            method = "tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$fieldTimeInTick(ServerLevel level, Operation<Long> original,
            @Local(argsOnly = true) BlockPos pos) {
        return ScheduledTickStepper.torchTime(level, pos, original.call(level));
    }

    @WrapOperation(
            method = "isToggledTooFrequently(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
            require = 1,
            allow = 1)
    private static Object localtime$fieldToggles(Map<?, ?> map, Object key, Function<?, ?> mapping,
            Operation<Object> original, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
        List<RedstoneTorchBlock.Toggle> list = ScheduledTickStepper.torchToggles(level, pos);
        return list != null ? list : original.call(map, key, mapping);
    }

    @WrapOperation(
            method = "isToggledTooFrequently(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localtime$fieldTime(Level level, Operation<Long> original,
            @Local(argsOnly = true) BlockPos pos) {
        return ScheduledTickStepper.torchTime(level, pos, original.call(level));
    }
}
