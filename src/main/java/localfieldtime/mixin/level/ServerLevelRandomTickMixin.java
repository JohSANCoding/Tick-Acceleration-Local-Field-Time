package localfieldtime.mixin.level;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.step.world.RandomTickStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks random ticks in {@code ServerLevel.tickChunk}: conditions the block and fluid callbacks of each ordinary draw
 * (the only call of each in the method) and records the chunk at its single return for extra rounds. Both callbacks
 * ask about the same position, so they agree without shared state. Thunder and precipitation are not touched.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelRandomTickMixin {
    @WrapWithCondition(
            method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"),
            require = 1,
            allow = 1)
    private boolean localfieldtime$ordinaryBlockDraw(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        RandomTickStepper stepper = RandomTickStepper.forLevel((ServerLevel) (Object) this);
        return stepper == null || stepper.ordinaryDraw(pos, true);
    }

    /** Reads the draw's block state (the only {@code BlockState} local) only to count a rejected draw once. */
    @WrapWithCondition(
            method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/material/FluidState;randomTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"),
            require = 1,
            allow = 1)
    private boolean localfieldtime$ordinaryFluidDraw(FluidState fluid, Level level, BlockPos pos, RandomSource random,
            @Local BlockState blockState) {
        RandomTickStepper stepper = RandomTickStepper.forLevel((ServerLevel) (Object) this);
        // A draw whose block callback was also due has already been counted by the block wrapper.
        return stepper == null || stepper.ordinaryDraw(pos, !blockState.isRandomlyTicking());
    }

    @Inject(
            method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1)
    private void localfieldtime$chunkTicked(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        RandomTickStepper stepper = RandomTickStepper.forLevel((ServerLevel) (Object) this);
        if (stepper != null) {
            stepper.chunkTicked(chunk, randomTickSpeed);
        }
    }
}
