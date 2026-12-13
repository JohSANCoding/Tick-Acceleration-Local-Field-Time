package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.time.BlockOwnTime;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks the four server-side {@code ServerLevel.getGameTime()} reads in {@code TrialSpawnerState} to return the owning
 * trial spawner's own time ({@link BlockOwnTime}). The read in {@code ParticleEmission.SMOKE_INSIDE_AND_TOP_FACE} is
 * client particles on a {@code Level} and is left alone.
 */
@Mixin(TrialSpawnerState.class)
public abstract class TrialSpawnerStateMixin {
    @Unique
    private static final String GAME_TIME = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J";

    @ModifyExpressionValue(
            method = "tickAndGetNext(Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawner;"
                    + "Lnet/minecraft/server/level/ServerLevel;)"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerState;",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localfieldtime$cooldownInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    /**
     * Compiled lambda (the next spawn delay after a spawn): the name changes between versions. It has exactly one
     * {@code TrialSpawner} parameter.
     */
    @ModifyExpressionValue(
            method = "lambda$tickAndGetNext$0",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private static long localfieldtime$spawnDelayInOwnTime(long gameTime,
            @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    /**
     * Compiled lambda (the ominous item-spawner cooldown): the name changes between versions. It has exactly one
     * {@code TrialSpawner} parameter.
     */
    @ModifyExpressionValue(
            method = "lambda$spawnOminousOminousItemSpawner$0",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private static long localfieldtime$itemSpawnerInOwnTime(long gameTime,
            @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    /** Uses the context {@link TrialSpawnerMixin} sets around the state update. */
    @ModifyExpressionValue(
            method = "timeToSpawnItemSpawner(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerStateData;)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localfieldtime$itemSpawnerReadyInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
