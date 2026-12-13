package localtime.mixin;

import localtime.step.AllowanceWindow;
import localtime.step.PlayerStepper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Unit W3b, rule V1, in {@code handleMovePlayer}; S is the largest step allowance of the player in this server tick and
 * the two before it, at least 1 ({@link PlayerStepper#recentAllowance}). A client in a fast field sends one movement
 * packet per local step.
 *
 * <ul>
 *   <li>The packet count above which the "moved too quickly" budget collapses to one packet ({@code if (i > 5) i = 1};
 *       javap of NeoForge 21.1.250: {@code iconst_5} at offset 408, the only {@code 5} in the method) becomes
 *       {@code 5 * S}.</li>
 *   <li>The budget per packet ({@code float f2 = flag ? 300.0F : 100.0F}; javap: {@code ldc_w 300.0f} at offset 482
 *       and {@code ldc_w 100.0f} at offset 488, one each in the method) is multiplied by S (round 2, review point 6):
 *       vanilla compares the squared distance from the tick's first position with {@code budget * packets}, which
 *       grows with the square of the steps for a client taking S steps per server tick.</li>
 * </ul>
 * With S = 1 nothing changes. "Moved wrongly" is untouched.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;

    @ModifyConstant(
            method = "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V",
            constant = @Constant(intValue = AllowanceWindow.VANILLA_PACKET_CAP),
            require = 1,
            allow = 1)
    private int localtime$packetCapPerStep(int vanillaCap) {
        return AllowanceWindow.packetCap(vanillaCap, PlayerStepper.recentAllowance(this.player));
    }

    @ModifyConstant(
            method = "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V",
            constant = {@Constant(floatValue = 100.0F), @Constant(floatValue = 300.0F)},
            require = 2,
            allow = 2)
    private float localtime$movementBudgetPerStep(float vanillaBudget) {
        return AllowanceWindow.movementBudget(vanillaBudget, PlayerStepper.recentAllowance(this.player));
    }
}
