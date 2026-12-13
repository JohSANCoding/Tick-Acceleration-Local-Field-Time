package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.BlockEntityStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the two periodic (modulo) game-time tests of the trial spawner's ticker read the
 * stepped block entity's local time. Its deadline comparisons ({@code nextMobSpawnsAt}, {@code cooldownEndsAt}, the
 * shutter delay) stay on game time: those deadlines are absolute game times, saved with the block and also written
 * outside the ticker, so they keep running on the outer clock (see the W4a report).
 *
 * <ul>
 * <li>{@code tryDetectPlayers}: the first {@code getGameTime()} (ordinal 0, javap offset 5) in
 * {@code (pos + time) % 20 != 0}, the player scan every 20 steps. The second read (offset 205) sets a spawn deadline
 * and is left alone. Without this a spawner at 1/4x whose steps never meet the residue would never detect a
 * player.</li>
 * <li>{@code isReadyToEjectItems}: its only read (offset 10), {@code (time - start) % 30 == 0}, one reward every 30
 * steps. Without this, at 1/4x the residue could be missed for ever (the spawner stays open and never finishes
 * ejecting), and at 4x it would be true for all four steps of one tick.</li>
 * </ul>
 */
@Mixin(TrialSpawnerData.class)
public abstract class LocalTimeTrialSpawnerMixin {
    @ModifyExpressionValue(
            method = "tryDetectPlayers",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J", ordinal = 0),
            require = 1,
            allow = 1)
    private long localtime$detectTime(long gameTime, @Local(argsOnly = true) ServerLevel level) {
        return BlockEntityStepper.localGameTime(level, gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToEjectItems",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$ejectTime(long gameTime, @Local(argsOnly = true) ServerLevel level) {
        return BlockEntityStepper.localGameTime(level, gameTime);
    }
}
