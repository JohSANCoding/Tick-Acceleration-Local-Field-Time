package localtime.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import localtime.clock.ClientRate;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W3b, rule C1: the client's tick length follows the local player's clock. {@code Minecraft.getTickTargetMillis(F)F}
 * is the only source of the client timer's tick length ({@code new DeltaTracker.Timer(20.0F, 0L,
 * this::getTickTargetMillis)}); vanilla returns {@code max(default, tickRateManager.millisecondsPerTick())} while the
 * level runs normally and the default otherwise. Both returns (javap of NeoForge 21.1.250: {@code freturn} at offsets 30
 * and 32, the only two) are multiplied by {@code 4 / clientRate}. Client only (listed under {@code "client"}).
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    // require 1 / allow 2: whether the two returns count as one injection or two, a missing method still fails.
    @ModifyReturnValue(method = "getTickTargetMillis(F)F", at = @At("RETURN"), require = 1, allow = 2)
    private float localtime$followLocalPlayerClock(float vanillaMillis) {
        return ClientRate.tickMillis(vanillaMillis, ClientRate.quarters());
    }
}
