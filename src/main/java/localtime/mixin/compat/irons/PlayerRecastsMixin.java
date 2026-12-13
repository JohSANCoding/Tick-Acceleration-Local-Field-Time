package localtime.mixin.compat.irons;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.compat.irons.IronsBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks Iron's Spells' {@code PlayerRecasts.tick(int)}, which advances recast windows when
 * {@code level.getGameTime() % ticks == 0} (the method's only {@code Level.getGameTime()} in 3.16.3). Applied only
 * when Iron's Spells is loaded. The logic is in {@link IronsBridge}.
 */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.capabilities.magic.PlayerRecasts", remap = false)
public abstract class PlayerRecastsMixin {
    /** The clock of the recast windows. */
    @ModifyExpressionValue(
            method = "tick(I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J", remap = false),
            require = 0,
            expect = 1,
            allow = 1,
            remap = false)
    private long localtime$recastClock(long original) {
        return IronsBridge.recastClock(original);
    }
}
