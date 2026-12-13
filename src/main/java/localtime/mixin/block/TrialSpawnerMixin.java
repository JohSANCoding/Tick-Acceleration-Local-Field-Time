package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localtime.step.OwnClock;
import localtime.step.BlockOwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4e, rule T3, in {@code TrialSpawner}. Its owner is the {@code stateAccessor} it was built with (the
 * {@code TrialSpawnerBlockEntity}, also after a load replaces the spawner), so a {@code TrialSpawner} answers its block
 * entity's offset ({@link OwnClock}).
 *
 * <ul>
 * <li>{@code tickServer}: the one {@code getGameTime()} read (javap offset 38, the spawn delay restarted when a tracked
 * mob is gone) reads own time directly. {@code tickClient}'s read (client) is not touched (T5).</li>
 * <li>{@code tickServer}: the one call of {@code TrialSpawnerState.tickAndGetNext} (javap offset 58) runs inside the
 * spawner's context ({@link BlockOwnTime#enter}), restored in a {@code finally}; the data-class reads below it
 * ({@code TrialSpawnerData.isReadyToSpawnNextMob}, {@code isReadyToOpenShutter}, {@code isReadyToEjectItems},
 * {@code isCooldownFinished}, {@code TrialSpawnerState.timeToSpawnItemSpawner}) use that context.</li>
 * </ul>
 * Both injectors are {@code require = 1, allow = 1}.
 */
@Mixin(TrialSpawner.class)
public abstract class TrialSpawnerMixin implements OwnClock {
    @Shadow
    @Final
    private TrialSpawner.StateAccessor stateAccessor;

    @Override
    public long localtime$timeOffset() {
        return BlockOwnTime.offsetOf(this.stateAccessor);
    }

    @ModifyExpressionValue(
            method = "tickServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Z)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$ownTime(long gameTime) {
        return BlockOwnTime.of(this.stateAccessor, gameTime);
    }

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
    private TrialSpawnerState localtime$inOwnTime(TrialSpawnerState state, BlockPos pos, TrialSpawner spawner,
            ServerLevel level, Operation<TrialSpawnerState> original) {
        long previous = BlockOwnTime.enter(this.stateAccessor);
        try {
            return original.call(state, pos, spawner, level);
        } finally {
            BlockOwnTime.exit(previous);
        }
    }
}
