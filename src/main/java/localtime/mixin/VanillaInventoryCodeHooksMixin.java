package localtime.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localtime.step.BlockEntityStepper;
import localtime.step.HopperClock;
import localtime.step.TickerViews;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4a, absolute-time audit: the same hopper cooldown comparison as {@code HopperBlockEntity.tryMoveInItem}, in
 * NeoForge's copy {@code VanillaInventoryCodeHooks.insertStack}. NeoForge exposes vanilla hoppers as an item-handler
 * capability, so hopper-to-hopper pushes normally take this path. The method calls
 * {@code HopperBlockEntity.getLastUpdateTime()} exactly twice (javap: offsets 149 and 156), destination first, source
 * second; each is selected by ordinal with {@code require = 1, allow = 1}. See {@link HopperClock}. A destination
 * whose stored time is another mod's mark (Lithium's sleeping hopper, {@link HopperClock#marked}) is keyed by
 * {@link HopperClock#markedDestinationKey} from the steps its position earns this tick.
 */
@Mixin(VanillaInventoryCodeHooks.class)
public abstract class VanillaInventoryCodeHooksMixin {
    @WrapOperation(
            method = "insertStack",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getLastUpdateTime()J",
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
            method = "insertStack",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getLastUpdateTime()J",
                    ordinal = 1),
            require = 1,
            allow = 1)
    private static long localtime$sourceKey(HopperBlockEntity source, Operation<Long> original) {
        return HopperClock.sourceKey(original.call(source), ((TickerViews.HopperStep) (Object) source).localtime$round());
    }
}
