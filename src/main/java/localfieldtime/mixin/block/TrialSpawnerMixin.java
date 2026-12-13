package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localfieldtime.time.BlockOwnTime;
import localfieldtime.time.OwnClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks {@code TrialSpawner.tickServer} so it runs in the spawner's own time. The spawner's owner is its
 * {@code stateAccessor} (the block entity, also after a load replaces the spawner), whose offset it answers as an
 * {@link OwnClock}. {@code tickClient}'s read is client-side and left alone.
 */
@Mixin(TrialSpawner.class)
public abstract class TrialSpawnerMixin implements OwnClock {
    @Shadow
    @Final
    private TrialSpawner.StateAccessor stateAccessor;

    @Override
    public long localfieldtime$timeOffset() {
        return BlockOwnTime.offsetOf(this.stateAccessor);
    }

    /** The only {@code getGameTime()} read in {@code tickServer}: the spawn delay restarted when a mob is gone. */
    @ModifyExpressionValue(
            method = "tickServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Z)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localfieldtime$ownTime(long gameTime) {
        return BlockOwnTime.of(this.stateAccessor, gameTime);
    }

    /**
     * The only {@code TrialSpawnerState.tickAndGetNext} call: runs it inside the spawner's own-time context, which the
     * {@code TrialSpawnerData} and {@code TrialSpawnerState} reads below it use. Restored in a {@code finally}.
     */
    @WrapOperation(
            method = "tickServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Z)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerState;tickAndGetNext("
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawner;"
                            + "Lnet/minecraft/server/level/ServerLevel;)"
                            + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerState;"),
            require = 1,
            allow = 1)
    private TrialSpawnerState localfieldtime$inOwnTime(TrialSpawnerState state, BlockPos pos, TrialSpawner spawner,
            ServerLevel level, Operation<TrialSpawnerState> original) {
        long previous = BlockOwnTime.enter(this.stateAccessor);
        try {
            return original.call(state, pos, spawner, level);
        } finally {
            BlockOwnTime.exit(previous);
        }
    }
}
