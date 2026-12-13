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
 * Unit W3b, rule V1: in {@code handleMovePlayer}, the packet count above which the "moved too quickly" budget collapses
 * to one packet ({@code if (i > 5) i = 1}; javap of NeoForge 21.1.250: {@code iconst_5} at offset 408, the only
 * {@code 5} in the method) becomes {@code 5 * S}, S the largest step allowance of the player in this server tick and
 * the two before it, at least 1 ({@link PlayerStepper#recentAllowance}). A client in a fast field sends one movement
 * packet per local step. Nothing else in the movement checks changes.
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
}
