package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.BlockEntityStepper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the conduit's server ticker reads the game time once, into a local {@code i}, and
 * uses it for its {@code % 40} pulse (frame check, effects, attack), its {@code % 80} ambient sound and its short
 * ambient-sound deadline {@code nextAmbientSoundActivation}.
 *
 * <ul>
 * <li>{@link #localtime$localTime}: the {@code getGameTime()} read becomes the stepped conduit's local time, so the two
 * modulo pulses run every 40 and 80 local steps, for the same reason as the beacon. The call occurs once in
 * {@code serverTick} (javap: offset 11).</li>
 * <li>{@link #localtime$deadlineRead} and {@link #localtime$deadlineWrite} (finding F3): the deadline stays in game
 * time. Its only read in {@code serverTick} ({@code GETFIELD} at javap offset 148, in {@code i > deadline}) is shifted
 * by this step's offset {@code local - game}, so the comparison is {@code game > deadline}; its only write
 * ({@code PUTFIELD} at offset 175, {@code i + 60 + random}) is shifted back by the same offset, so the stored deadline
 * is {@code game + 60 + random}. Without this the conduit stored a local-time deadline, and after leaving a fast field
 * (reads fall back to game time) its short ambient sound stayed silent for as long as the local clock had run ahead.
 * In a field the short sound therefore keeps vanilla's cadence in game ticks, like the trial spawner's deadlines.</li>
 * </ul>
 *
 * <p>Only the conduit taking the planned step sees local time (the offset is 0 otherwise, which makes both deadline
 * adapters the identity). Each injector is {@code require = 1, allow = 1}.
 */
@Mixin(ConduitBlockEntity.class)
public abstract class LocalTimeConduitMixin {
    @Unique
    private static final String SERVER_TICK = "serverTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;)V";
    @Unique
    private static final String DEADLINE =
            "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;nextAmbientSoundActivation:J";

    @ModifyExpressionValue(
            method = SERVER_TICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localtime$localTime(long gameTime, @Local(argsOnly = true) ConduitBlockEntity conduit) {
        return BlockEntityStepper.localGameTime(conduit, gameTime);
    }

    @ModifyExpressionValue(
            method = SERVER_TICK,
            at = @At(value = "FIELD", target = DEADLINE, opcode = Opcodes.GETFIELD),
            require = 1,
            allow = 1)
    private static long localtime$deadlineRead(long deadline, @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) ConduitBlockEntity conduit) {
        return deadline + localtime$offset(level, conduit);
    }

    @WrapOperation(
            method = SERVER_TICK,
            at = @At(value = "FIELD", target = DEADLINE, opcode = Opcodes.PUTFIELD),
            require = 1,
            allow = 1)
    private static void localtime$deadlineWrite(ConduitBlockEntity instance, long deadline, Operation<Void> original,
            @Local(argsOnly = true) Level level, @Local(argsOnly = true) ConduitBlockEntity conduit) {
        original.call(instance, deadline - localtime$offset(level, conduit));
    }

    /** Local time minus game time for {@code conduit}'s current step: 0 unless it is taking a planned step. */
    @Unique
    private static long localtime$offset(Level level, ConduitBlockEntity conduit) {
        long game = level.getGameTime();
        return BlockEntityStepper.localGameTime(conduit, game) - game;
    }
}
