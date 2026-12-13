package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.AllowanceWindow;
import localtime.step.PlayerStepper;
import localtime.step.StepPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W3b, rule V2: in {@code handleBlockBreakAction}, at STOP only, the elapsed step count
 * {@code j = gameTicks - destroyProgressStart} is increased by the steps this STOP needs to reach vanilla's acceptance
 * ({@code progress * (j + 1) >= 0.7}), taken from one budget of {@code N - 1} steps per player per server tick, N the
 * player's step allowance this server tick ({@link AllowanceWindow#takeMiningSlack}; 0 at normal and slow rates).
 * What one STOP took is not available to another STOP of the same player in the same server tick. The hook is the
 * second of the two reads of {@code gameTicks} in the method (javap of NeoForge 21.1.250: offset 228 is START's
 * {@code destroyProgressStart = gameTicks}, offset 491 is STOP's, inside the {@code pos.equals(destroyPos)} branch).
 * A client in a fast field may be up to N - 1 steps ahead of the server's last tick; without this a quick block is
 * refused, reappears and breaks one tick later. The delayed destroy that follows a refused STOP is unchanged.
 *
 * <p>To know what a STOP needs, the hook reads the block's progress per step the way vanilla does on the next lines
 * ({@code getBlockState(pos).getDestroyProgress(player, player.level(), pos)}, nothing for air), only while budget is
 * left; so at a fast rate that call (and NeoForge's break speed event) runs once more per STOP.
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
    @Shadow
    @Final
    protected ServerPlayer player;

    @Shadow
    protected ServerLevel level;

    @Shadow
    private int destroyProgressStart;

    @ModifyExpressionValue(
            method = "handleBlockBreakAction(Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;"
                    + "Lnet/minecraft/core/Direction;II)V",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;gameTicks:I", ordinal = 1),
            require = 1,
            allow = 1)
    private int localtime$stopWithinThisTicksSteps(int gameTicks, @Local(argsOnly = true) BlockPos pos) {
        int allowance = PlayerStepper.stepsThisTick(this.player);
        if (AllowanceWindow.miningSlack(allowance) == 0) {
            return gameTicks;
        }
        int tick = this.player.server.getTickCount();
        AllowanceWindow window = ((StepPlayer) this.player).localtime$allowancesOrCreate();
        if (window.miningSlackUsed(tick) >= AllowanceWindow.miningSlack(allowance)) {
            return gameTicks; // budget spent: vanilla's check as is
        }
        BlockState state = this.level.getBlockState(pos);
        if (state.isAir()) {
            return gameTicks; // vanilla does not check air
        }
        float perStep = state.getDestroyProgress(this.player, this.player.level(), pos);
        return gameTicks + window.takeMiningSlack(tick, allowance, perStep, gameTicks - this.destroyProgressStart);
    }
}
