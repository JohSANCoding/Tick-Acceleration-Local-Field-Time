package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.BlockOwnTime;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4e, rule T3, in {@code TrialSpawnerData}: all eight {@code getGameTime()} reads (javap, all
 * {@code ServerLevel.getGameTime}) return the owning trial spawner's own time ({@link BlockOwnTime}).
 *
 * <ul>
 * <li>Direct, from the {@code TrialSpawner} argument: {@code tryDetectPlayers} (two reads: the every-20-ticks scan
 * phase at offset 5 and the 40-tick delay after detection at offset 205) and {@code resetAfterBecomingOminous} (two
 * reads: the next spawn at offset 72 and the item-spawner cooldown at offset 93).</li>
 * <li>From the context set by {@code TrialSpawnerMixin} around the state update: {@code isReadyToSpawnNextMob},
 * {@code isReadyToOpenShutter}, {@code isReadyToEjectItems}, {@code isCooldownFinished} (one read each).</li>
 * </ul>
 * Every injector is {@code require = 1} with {@code allow} equal to the reads in its method.
 */
@Mixin(TrialSpawnerData.class)
public abstract class TrialSpawnerDataMixin {
    @Unique
    private static final String GAME_TIME = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J";

    @ModifyExpressionValue(
            method = "tryDetectPlayers(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawner;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private long localtime$detectInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "resetAfterBecomingOminous(Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawner;"
                    + "Lnet/minecraft/server/level/ServerLevel;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private long localtime$ominousInOwnTime(long gameTime, @Local(argsOnly = true) TrialSpawner spawner) {
        return BlockOwnTime.of(spawner, gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToSpawnNextMob(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/entity/trialspawner/TrialSpawnerConfig;I)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localtime$spawnInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToOpenShutter(Lnet/minecraft/server/level/ServerLevel;FI)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localtime$shutterInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToEjectItems(Lnet/minecraft/server/level/ServerLevel;FI)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localtime$ejectInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "isCooldownFinished(Lnet/minecraft/server/level/ServerLevel;)Z",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private long localtime$cooldownInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
