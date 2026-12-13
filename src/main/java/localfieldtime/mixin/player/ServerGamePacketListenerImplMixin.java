package localfieldtime.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localfieldtime.step.player.AllowanceWindow;
import localfieldtime.step.player.PlayerAllowance;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks the "moved too quickly" limits in {@code handleMovePlayer} and {@code handleMoveVehicle}, scaled by S, the
 * player's largest step allowance over the last three server ticks ({@link PlayerAllowance#recentAllowance}); a client
 * in a fast field sends one packet per local step. With S = 1 nothing changes. The handlers multiply whatever value
 * other mods' changes to the same constants produce; {@code require = 0} because a miss only loses the relaxation.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final String HANDLE_MOVE_PLAYER =
            "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V";
    private static final String HANDLE_MOVE_VEHICLE =
            "handleMoveVehicle(Lnet/minecraft/network/protocol/game/ServerboundMoveVehiclePacket;)V";

    @Shadow
    public ServerPlayer player;

    /** The only {@code 5} in the method, the packet cap {@code if (i > 5) i = 1}: becomes {@code 5 * S}. */
    @ModifyExpressionValue(
            method = HANDLE_MOVE_PLAYER,
            at = @At(value = "CONSTANT", args = "intValue=" + AllowanceWindow.VANILLA_PACKET_CAP),
            require = 0,
            expect = 1,
            allow = 1)
    private int localfieldtime$packetCapPerStep(int vanillaCap) {
        return AllowanceWindow.packetCap(vanillaCap, PlayerAllowance.recentAllowance(this.player));
    }

    /**
     * The per-packet budget {@code flag ? 300.0F : 100.0F} (one of each in the method), multiplied by S: vanilla
     * compares a squared distance with {@code budget * packets}, which grows with the square of the steps.
     */
    @ModifyExpressionValue(
            method = HANDLE_MOVE_PLAYER,
            at = {
                @At(value = "CONSTANT", args = "floatValue=100.0"),
                @At(value = "CONSTANT", args = "floatValue=300.0")
            },
            require = 0,
            expect = 2,
            allow = 2)
    private float localfieldtime$movementBudgetPerStep(float vanillaBudget) {
        return AllowanceWindow.movementBudget(vanillaBudget, PlayerAllowance.recentAllowance(this.player));
    }

    /**
     * The vehicle limit, the only {@code 100.0} in {@code handleMoveVehicle} (a squared distance since the last
     * connection tick): becomes {@code 100.0 * S * S} ({@link AllowanceWindow#vehicleBudget}).
     */
    @ModifyExpressionValue(
            method = HANDLE_MOVE_VEHICLE,
            at = @At(value = "CONSTANT", args = "doubleValue=100.0"),
            require = 0,
            expect = 1,
            allow = 1)
    private double localfieldtime$vehicleBudgetPerStep(double vanillaLimit) {
        return AllowanceWindow.vehicleBudget(vanillaLimit, PlayerAllowance.recentAllowance(this.player));
    }
}
