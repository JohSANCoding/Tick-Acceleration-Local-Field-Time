package localfieldtime.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localfieldtime.client.LocalPlayerClock;
import localfieldtime.time.ClientRate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Client hooks in {@code Minecraft}: the client's tick length follows the local player's clock, while ambient block
 * animation stays at 20 samples a second. Client only.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    /**
     * Both returns of {@code getTickTargetMillis}, the only source of the client timer's tick length, are multiplied
     * by {@code 4 / clientRate}. Require 1, allow 2: whether the two returns count as one injection or two, a missing
     * method still fails.
     */
    @ModifyReturnValue(method = "getTickTargetMillis(F)F", at = @At("RETURN"), require = 1, allow = 2)
    private float localfieldtime$followLocalPlayerClock(float vanillaMillis) {
        return ClientRate.tickMillis(vanillaMillis, ClientRate.quarters());
    }

    /**
     * The only {@code ClientLevel.animateTick} call in {@code tick()}, inside vanilla's not-paused check: run
     * {@code 4 / clientRate} times per client tick on average.
     */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;animateTick(III)V"),
            require = 1,
            allow = 1)
    private void localfieldtime$ambientOnServerClock(ClientLevel level, int x, int y, int z, Operation<Void> original) {
        for (int i = LocalPlayerClock.ambientCalls(); i > 0; i--) {
            original.call(level, x, y, z);
        }
    }
}
