package localtime.mixin.level;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.world.RandomTickStepper;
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
 * Unit W4b's hooks in {@code ServerLevel.tickChunk(LevelChunk, int)}. Each targets an instruction that occurs exactly once
 * in that method in NeoForge 21.1.250 ({@code javap -c}: {@code BlockState.randomTick} at bytecode 462,
 * {@code FluidState.randomTick} at 489, the single {@code return} at 518) and is declared {@code require = 1, allow = 1}.
 * With no field in the level ({@link RandomTickStepper#forLevel} is {@code null}) each returns at once.
 *
 * <ol>
 * <li>{@link #localtime$ordinaryBlockDraw} and {@link #localtime$ordinaryFluidDraw}: conditions vanilla's two random-tick
 * callbacks of one ordinary draw. Both ask the stepper about the same position, so they take the same decision without
 * sharing state. The fluid wrapper reads the draw's block state (the one local of that type) only to count a rejected
 * draw once.</li>
 * <li>{@link #localtime$chunkTicked}: at the end of the method, records the chunk for extra rounds.</li>
 * </ol>
 * Thunder and precipitation are not touched.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelRandomTickMixin {
    @WrapWithCondition(
            method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"),
            require = 1,
            allow = 1)
    private boolean localtime$ordinaryBlockDraw(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        RandomTickStepper stepper = RandomTickStepper.forLevel((ServerLevel) (Object) this);
        return stepper == null || stepper.ordinaryDraw(pos, true);
    }

    @WrapWithCondition(
            method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/material/FluidState;randomTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"),
            require = 1,
            allow = 1)
    private boolean localtime$ordinaryFluidDraw(FluidState fluid, Level level, BlockPos pos, RandomSource random,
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
    private void localtime$chunkTicked(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        RandomTickStepper stepper = RandomTickStepper.forLevel((ServerLevel) (Object) this);
        if (stepper != null) {
            stepper.chunkTicked(chunk, randomTickSpeed);
        }
    }
}
