package localfieldtime.time;

import localfieldtime.step.block.BlockEntityStepper;
import localfieldtime.step.block.TickerViews;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

/**
 * The {@link HopperClock} keys of a real hopper, for the two hooked cooldown comparisons
 * ({@code HopperBlockEntity.tryMoveInItem} and NeoForge's {@code VanillaInventoryCodeHooks.insertStack}): reads the
 * round and steps the hopper recorded at its last step ({@link TickerViews.HopperStep}). Server thread only.
 */
public final class HopperKeys {
    private HopperKeys() {
    }

    /** The key read in place of the destination's stored time {@code ticked}. */
    public static long destination(HopperBlockEntity destination, long ticked) {
        if (HopperClock.marked(ticked)) {
            return HopperClock.markedDestinationKey(BlockEntityStepper.stepsThisTick(destination));
        }
        TickerViews.HopperStep step = (TickerViews.HopperStep) (Object) destination;
        return HopperClock.destinationKey(ticked, step.localfieldtime$round(), step.localfieldtime$earnedSteps());
    }

    /** The key read in place of the source's stored time {@code ticked}. */
    public static long source(HopperBlockEntity source, long ticked) {
        return HopperClock.sourceKey(ticked, ((TickerViews.HopperStep) (Object) source).localfieldtime$round());
    }
}
