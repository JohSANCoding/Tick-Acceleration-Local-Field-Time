package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.BlockEntityStepper;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the two periodic (modulo) game-time tests of the trial spawner's ticker read the
 * stepped block entity's local time. Its deadline comparisons ({@code nextMobSpawnsAt}, {@code cooldownEndsAt}, the
 * shutter delay) stay on game time: those deadlines are absolute game times, saved with the block and also written
 * outside the ticker, so they keep running on the outer clock (see the W4a report).
 *
 * <p>{@code TrialSpawnerData} does not know its block entity, so local time applies only when the block entity taking
 * the planned step is a trial spawner whose data is this very object ({@link #localtime$ownTime}); a call from any
 * other block entity's step sees vanilla's value.
 *
 * <ul>
 * <li>{@code tryDetectPlayers}: the first {@code getGameTime()} (ordinal 0, javap offset 5) in
 * {@code (pos + time) % 20 != 0}, the player scan every 20 steps. The second read (offset 205) sets a spawn deadline
 * and is left alone. Without this a spawner at 1/4x whose steps never meet the residue would never detect a
 * player.</li>
 * <li>{@code isReadyToEjectItems}: its only read (offset 10), {@code (time - start) % 30 == 0}, one reward every 30
 * steps. Without this, at 1/4x the residue could be missed for ever (the spawner stays open and never finishes
 * ejecting), and at 4x it would be true for all four steps of one tick. Known limit (finding F4, not fixed): vanilla
 * computes {@code (float) (time - start) % 30}; with local time, {@code time - start} grows with the field's continuous
 * uptime (local time runs ahead of the game time {@code start} is taken from), and once it passes 2^24 consecutive
 * values round to the same float, so rewards eject faster than one per 30 steps. That needs about 33 hours of continuous
 * time in an 8x field (about 27 minutes at the experimental 512x). The ejection cadence is also shifted against the
 * start of the cooldown by {@code (local - game) mod 30}, so the first reward can come up to 29 local steps earlier
 * or later than in vanilla.</li>
 * </ul>
 */
@Mixin(TrialSpawnerData.class)
public abstract class LocalTimeTrialSpawnerMixin {
    @ModifyExpressionValue(
            method = "tryDetectPlayers",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J", ordinal = 0),
            require = 1,
            allow = 1)
    private long localtime$detectTime(long gameTime) {
        return localtime$ownTime(gameTime);
    }

    @ModifyExpressionValue(
            method = "isReadyToEjectItems",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J"),
            require = 1,
            allow = 1)
    private long localtime$ejectTime(long gameTime) {
        return localtime$ownTime(gameTime);
    }

    /** Local time if the block entity taking the planned step owns this data; {@code gameTime} otherwise. */
    @Unique
    private long localtime$ownTime(long gameTime) {
        BlockEntity stepping = BlockEntityStepper.steppingBlockEntity();
        if (stepping instanceof TrialSpawnerBlockEntity spawner
                && spawner.getTrialSpawner().getData() == (Object) this) {
            return BlockEntityStepper.localGameTime(spawner, gameTime);
        }
        return gameTime;
    }
}
