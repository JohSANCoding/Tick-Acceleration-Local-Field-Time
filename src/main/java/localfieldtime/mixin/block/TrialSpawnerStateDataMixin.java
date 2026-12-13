package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.time.BlockOwnTime;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks all eight {@code ServerLevel.getGameTime()} reads in {@code TrialSpawnerStateData} to return the owning trial
 * spawner's own time ({@link BlockOwnTime}). {@code tryDetectPlayers} and {@code resetAfterBecomingOminous} (two reads
 * each) take the spawner from their argument; the four {@code isReady...}/{@code isCooldownFinished} checks (one read
 * each) use the context {@link TrialSpawnerMixin} sets around the state update.
 */
@Mixin(TrialSpawnerStateData.class)
public abstract class TrialSpawnerStateDataMixin {
    @Unique
    private static final String GAME_TIME = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J";

    @ModifyExpressionValue(
            method = "tryDetectPlayers(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawner;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private long localfieldtime$detectInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "resetAfterBecomingOminous(Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawner;"
                    + "Lnet/minecraft/server/level/ServerLevel;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private long localfieldtime$ominousInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToSpawnNextMob(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerConfig;I)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localfieldtime$spawnInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToOpenShutter(Lnet/minecraft/server/level/ServerLevel;FI)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localfieldtime$shutterInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToEjectItems(Lnet/minecraft/server/level/ServerLevel;FI)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localfieldtime$ejectInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "isCooldownFinished(Lnet/minecraft/server/level/ServerLevel;)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localfieldtime$cooldownInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
