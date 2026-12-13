package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localfieldtime.step.block.BlockStepContext;
import localfieldtime.step.block.TickerViews;
import localfieldtime.time.HopperClock;
import localfieldtime.time.HopperKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks {@code HopperBlockEntity} so the transfer-cooldown comparison uses round keys ({@link HopperClock}).
 * {@code tickedGameTime} keeps vanilla's value; only the comparison in {@code tryMoveInItem} reads it through a key.
 * Also stores the round and earned steps of the hopper's current step for {@link HopperKeys}.
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityMixin implements TickerViews.HopperStep {
    @Unique
    private int localfieldtime$round = 1;
    @Unique
    private int localfieldtime$earnedSteps = 1;

    /**
     * Head of {@code pushItemsTick}, the hopper's ticker: records this step's round and earned steps (1 and 1 when the
     * call is not this hopper's own planned step, for example another block entity calling the ticker).
     */
    @Inject(
            method = "pushItemsTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private static void localfieldtime$recordStep(Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper,
            CallbackInfo ci) {
        ((TickerViews.HopperStep) (Object) hopper).localfieldtime$setStep(
                BlockStepContext.stepRound(hopper), BlockStepContext.stepsEarned(hopper));
    }

    /**
     * The first of exactly two {@code tickedGameTime} reads in {@code tryMoveInItem}, the destination's. A destination
     * carrying another mod's mark (Lithium's sleeping hopper) is keyed from the steps its position earns this tick.
     */
    @WrapOperation(
            method = "tryMoveInItem",
            at = @At(value = "FIELD",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;tickedGameTime:J",
                    opcode = Opcodes.GETFIELD,
                    ordinal = 0),
            require = 1,
            allow = 1)
    private static long localfieldtime$destinationKey(HopperBlockEntity destination, Operation<Long> original) {
        return HopperKeys.destination(destination, original.call(destination));
    }

    /** The second {@code tickedGameTime} read in {@code tryMoveInItem}, the source's. */
    @WrapOperation(
            method = "tryMoveInItem",
            at = @At(value = "FIELD",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;tickedGameTime:J",
                    opcode = Opcodes.GETFIELD,
                    ordinal = 1),
            require = 1,
            allow = 1)
    private static long localfieldtime$sourceKey(HopperBlockEntity source, Operation<Long> original) {
        return HopperKeys.source(source, original.call(source));
    }

    @Override
    public void localfieldtime$setStep(int round, int earnedSteps) {
        this.localfieldtime$round = round;
        this.localfieldtime$earnedSteps = earnedSteps;
    }

    @Override
    public int localfieldtime$round() {
        return this.localfieldtime$round;
    }

    @Override
    public int localfieldtime$earnedSteps() {
        return this.localfieldtime$earnedSteps;
    }
}
