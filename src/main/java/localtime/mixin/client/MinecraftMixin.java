package localtime.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localtime.client.LocalPlayerClock;
import localtime.clock.ClientRate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Client hooks in {@code Minecraft}. Client only (listed under {@code "client"}).
 *
 * <ul>
 *   <li>Unit W3b, rule C1: the client's tick length follows the local player's clock.
 *       {@code Minecraft.getTickTargetMillis(F)F} is the only source of the client timer's tick length
 *       ({@code new DeltaTracker.Timer(20.0F, 0L, this::getTickTargetMillis)}); vanilla returns
 *       {@code max(default, tickRateManager.millisecondsPerTick())} while the level runs normally and the default
 *       otherwise. Both returns (javap of NeoForge 21.1.250: {@code freturn} at offsets 30 and 32, the only two) are
 *       multiplied by {@code 4 / clientRate}.</li>
 *   <li>Unit W3b round 2 (review point 1): the single call of {@code ClientLevel.animateTick(III)V} in
 *       {@code tick()V} (javap: {@code invokevirtual} at offset 773, the only call in the class, inside vanilla's
 *       not-paused and running-normally check) runs {@link LocalPlayerClock#ambientCalls} times: {@code 4 / clientRate}
 *       per client tick on average, so the ambient block samples stay at 20 a second.</li>
 * </ul>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    // require 1 / allow 2: whether the two returns count as one injection or two, a missing method still fails.
    @ModifyReturnValue(method = "getTickTargetMillis(F)F", at = @At("RETURN"), require = 1, allow = 2)
    private float localtime$followLocalPlayerClock(float vanillaMillis) {
        return ClientRate.tickMillis(vanillaMillis, ClientRate.quarters());
    }

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;animateTick(III)V"),
            require = 1,
            allow = 1)
    private void localtime$ambientOnServerClock(ClientLevel level, int x, int y, int z, Operation<Void> original) {
        for (int i = LocalPlayerClock.ambientCalls(); i > 0; i--) {
            original.call(level, x, y, z);
        }
    }
}
