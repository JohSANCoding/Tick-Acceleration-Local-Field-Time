package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.AllowanceWindow;
import localtime.step.PlayerStepper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W3b, rule V2: in {@code handleBlockBreakAction}, at STOP only, the elapsed step count
 * {@code j = gameTicks - destroyProgressStart} is increased by {@code N - 1}, N the player's step allowance this
 * server tick ({@link AllowanceWindow#miningSlack}; 0 extra at normal and slow rates). The hook is the second of the
 * two reads of {@code gameTicks} in the method (javap of NeoForge 21.1.250: offset 228 is START's
 * {@code destroyProgressStart = gameTicks}, offset 491 is STOP's). A client in a fast field may be up to N - 1 steps
 * ahead of the server's last tick; without this a quick block is refused, reappears and breaks one tick later. The
 * delayed destroy that follows a refused STOP is unchanged.
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
    @Shadow
    @Final
    protected ServerPlayer player;

    @ModifyExpressionValue(
            method = "handleBlockBreakAction(Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;"
                    + "Lnet/minecraft/core/Direction;II)V",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;gameTicks:I", ordinal = 1),
            require = 1,
            allow = 1)
    private int localtime$stopWithinThisTicksSteps(int gameTicks) {
        return gameTicks + AllowanceWindow.miningSlack(PlayerStepper.stepsThisTick(this.player));
    }
}
