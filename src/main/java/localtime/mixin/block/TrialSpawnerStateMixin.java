package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.BlockOwnTime;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4e, rule T3, in {@code TrialSpawnerState}: all four server-side {@code getGameTime()} reads (javap, all
 * {@code ServerLevel.getGameTime}) return the owning trial spawner's own time ({@link BlockOwnTime}).
 *
 * <ul>
 * <li>Direct, from the {@code TrialSpawner} argument: {@code tickAndGetNext} (offset 247, the reward cooldown set when
 * the last mob has died); its lambda {@code lambda$tickAndGetNext$1} (the next spawn delay after a spawn, offset 24);
 * the lambda {@code lambda$spawnOminousOminousItemSpawner$3} (the ominous item-spawner cooldown, offset 69). The two
 * lambdas are targeted by their compiled names (NeoForge 21.1.250, confirmed with javap); each has exactly one
 * {@code TrialSpawner} parameter.</li>
 * <li>From the context set around the state update ({@code TrialSpawnerMixin}): {@code timeToSpawnItemSpawner}.</li>
 * </ul>
 * The read in {@code ParticleEmission.SMOKE_INSIDE_AND_TOP_FACE} (a {@code Level}, client particles) is not touched (T5).
 * Every injector is {@code require = 1, allow = 1}.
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
    private long localtime$cooldownInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "lambda$tickAndGetNext$1",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private static long localtime$spawnDelayInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "lambda$spawnOminousOminousItemSpawner$3",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private static long localtime$itemSpawnerInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "timeToSpawnItemSpawner(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerData;)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localtime$itemSpawnerReadyInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
