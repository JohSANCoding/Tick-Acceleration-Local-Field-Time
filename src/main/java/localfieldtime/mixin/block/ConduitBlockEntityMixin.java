package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.step.block.BlockStepContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks {@code ConduitBlockEntity.serverTick}, which reads game time once into a local used for its {@code % 40}
 * pulse, its {@code % 80} sound and the deadline {@code nextAmbientSoundActivation}. The pulses read the stepped
 * conduit's local time; the deadline stays in game time, so leaving a fast field does not silence the sound.
 * Only the conduit taking its own planned step sees local time; otherwise every handler is the identity.
 */
@Mixin(ConduitBlockEntity.class)
public abstract class ConduitBlockEntityMixin {
    @Unique
    private static final String SERVER_TICK = "serverTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;)V";
    @Unique
    private static final String DEADLINE =
            "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;nextAmbientSoundActivation:J";

    /** The only {@code getGameTime()} call in {@code serverTick}: becomes the conduit's local step time. */
    @ModifyExpressionValue(
            method = SERVER_TICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
            require = 1,
            allow = 1)
    private static long localfieldtime$localTime(long gameTime, @Local(argsOnly = true) ConduitBlockEntity conduit) {
        return BlockStepContext.localGameTime(conduit, gameTime);
    }

    /**
     * The only read of the deadline (in {@code time > deadline}): shifted by this step's {@code local - game}
     * offset, so the comparison is made in game time.
     */
    @ModifyExpressionValue(
            method = SERVER_TICK,
            at = @At(value = "FIELD", target = DEADLINE, opcode = Opcodes.GETFIELD),
            require = 1,
            allow = 1)
    private static long localfieldtime$deadlineRead(long deadline, @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) ConduitBlockEntity conduit) {
        return deadline + BlockStepContext.localTimeOffset(level, conduit);
    }

    /** The only write of the deadline ({@code time + 60 + random}): shifted back, so the stored value is game time. */
    @WrapOperation(
            method = SERVER_TICK,
            at = @At(value = "FIELD", target = DEADLINE, opcode = Opcodes.PUTFIELD),
            require = 1,
            allow = 1)
    private static void localfieldtime$deadlineWrite(ConduitBlockEntity instance, long deadline,
            Operation<Void> original,
            @Local(argsOnly = true) Level level, @Local(argsOnly = true) ConduitBlockEntity conduit) {
        original.call(instance, deadline - BlockStepContext.localTimeOffset(level, conduit));
    }
}
