package localtime.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localtime.step.BlockEntityStepper;
import localtime.step.HopperClock;
import localtime.step.TickerViews;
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
 * Unit W4a, absolute-time audit: hopper transfer-cooldown synchronisation on local clocks (see {@link HopperClock}).
 * {@code tickedGameTime} keeps vanilla's value; only the comparison in {@code tryMoveInItem} reads it through a key.
 *
 * <ul>
 * <li>{@link #localtime$recordStep}, head of {@code pushItemsTick} (the hopper's ticker): records the round of the
 * step being taken and the steps the hopper earned this tick (1 and 1 outside a planned step of this same hopper, for
 * example when another block entity's step calls this hopper's ticker directly).</li>
 * <li>{@link #localtime$destinationKey} and {@link #localtime$sourceKey}: the two {@code GETFIELD tickedGameTime} in
 * {@code tryMoveInItem}, the destination's first and the source's second (javap: offsets 163 and 168, exactly two
 * reads in that method). Each is selected by ordinal with {@code require = 1, allow = 1}. A destination whose stored
 * time is another mod's mark (Lithium's sleeping hopper, {@link HopperClock#marked}) is keyed by
 * {@link HopperClock#markedDestinationKey} from the steps its position earns this tick.</li>
 * </ul>
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityMixin implements TickerViews.HopperStep {
    @Unique
    private int localtime$round = 1;
    @Unique
    private int localtime$earnedSteps = 1;

    @Inject(
            method = "pushItemsTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1)
    private static void localtime$recordStep(Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper,
            CallbackInfo ci) {
        ((TickerViews.HopperStep) (Object) hopper).localtime$setStep(
                BlockEntityStepper.stepRound(hopper), BlockEntityStepper.stepsEarned(hopper));
    }

    @WrapOperation(
            method = "tryMoveInItem",
            at = @At(value = "FIELD",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;tickedGameTime:J",
                    opcode = Opcodes.GETFIELD,
                    ordinal = 0),
            require = 1,
            allow = 1)
    private static long localtime$destinationKey(HopperBlockEntity destination, Operation<Long> original) {
        long ticked = original.call(destination);
        if (HopperClock.marked(ticked)) {
            return HopperClock.markedDestinationKey(BlockEntityStepper.stepsThisTick(destination));
        }
        TickerViews.HopperStep step = (TickerViews.HopperStep) (Object) destination;
        return HopperClock.destinationKey(ticked, step.localtime$round(), step.localtime$earnedSteps());
    }

    @WrapOperation(
            method = "tryMoveInItem",
            at = @At(value = "FIELD",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;tickedGameTime:J",
                    opcode = Opcodes.GETFIELD,
                    ordinal = 1),
            require = 1,
            allow = 1)
    private static long localtime$sourceKey(HopperBlockEntity source, Operation<Long> original) {
        return HopperClock.sourceKey(original.call(source), ((TickerViews.HopperStep) (Object) source).localtime$round());
    }

    @Override
    public void localtime$setStep(int round, int earnedSteps) {
        this.localtime$round = round;
        this.localtime$earnedSteps = earnedSteps;
    }

    @Override
    public int localtime$round() {
        return this.localtime$round;
    }

    @Override
    public int localtime$earnedSteps() {
        return this.localtime$earnedSteps;
    }
}
