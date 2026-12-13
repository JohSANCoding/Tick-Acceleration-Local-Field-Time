package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localfieldtime.time.HopperClock;
import localfieldtime.time.HopperKeys;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks NeoForge's copy of the hopper cooldown comparison, {@code VanillaInventoryCodeHooks.insertStack}, which
 * hopper-to-hopper pushes normally take, to use round keys as in {@link HopperBlockEntityMixin}. The method calls
 * {@code HopperBlockEntity.getLastUpdateTime()} exactly twice: destination first (ordinal 0), source second
 * (ordinal 1). See {@link HopperClock}.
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
    private static long localfieldtime$destinationKey(HopperBlockEntity destination, Operation<Long> original) {
        return HopperKeys.destination(destination, original.call(destination));
    }

    @WrapOperation(
            method = "insertStack",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getLastUpdateTime()J",
                    ordinal = 1),
            require = 1,
            allow = 1)
    private static long localfieldtime$sourceKey(HopperBlockEntity source, Operation<Long> original) {
        return HopperKeys.source(source, original.call(source));
    }
}
