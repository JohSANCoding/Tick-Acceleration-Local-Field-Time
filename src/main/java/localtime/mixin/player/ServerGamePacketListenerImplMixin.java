package localtime.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.player.AllowanceWindow;
import localtime.step.player.PlayerAllowance;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W3b, rule V1, in {@code handleMovePlayer}; S is the largest step allowance of the player in this server tick and
 * the two before it, at least 1 ({@link PlayerAllowance#recentAllowance}). A client in a fast field sends one movement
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
 * With S = 1 nothing changes. "Moved wrongly" is untouched. Unit W3c adds the vehicle's limit in
 * {@code handleMoveVehicle} ({@link #localtime$vehicleBudgetPerStep}, rule R8).
 *
 * <h2>Other mods on the same constants</h2>
 * These were {@code @ModifyConstant} with {@code require} equal to the number of constants. {@code @ModifyConstant}
 * does not stack: of several mods naming one constant only the highest mixin priority is applied and the others are
 * skipped, and a skipped injector with {@code require > 0} fails the whole class. That happened in a real pack
 * (I'm Fast 1.0.3 takes 100.0F and 300.0F at priority 2000; Smooth Movement 2.7 also modifies the method), and the
 * game did not load. They are now MixinExtras {@code @ModifyExpressionValue} on the same constants, which stacks: the
 * value this handler receives is whatever the winning {@code @ModifyConstant} produced, and it is multiplied by S.
 *
 * <p>{@code require = 0}: these three only relax a server check so that a fast client is not pulled back. If another
 * mod has removed the constants outright, losing the relaxation is better than failing to load; the worst outcome is
 * "moved too quickly" rubber-banding in a fast field on a multiplayer server (the single-player owner is exempt from
 * that check in vanilla). {@code expect} keeps the intended count: the project's GameTest server run sets
 * {@code mixin.debug.countInjections}, under which a count below {@code expect} is an error.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final String HANDLE_MOVE_PLAYER =
            "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V";
    private static final String HANDLE_MOVE_VEHICLE =
            "handleMoveVehicle(Lnet/minecraft/network/protocol/game/ServerboundMoveVehiclePacket;)V";

    @Shadow
    public ServerPlayer player;

    @ModifyExpressionValue(
            method = HANDLE_MOVE_PLAYER,
            at = @At(value = "CONSTANT", args = "intValue=" + AllowanceWindow.VANILLA_PACKET_CAP),
            require = 0,
            expect = 1,
            allow = 1)
    private int localtime$packetCapPerStep(int vanillaCap) {
        return AllowanceWindow.packetCap(vanillaCap, PlayerAllowance.recentAllowance(this.player));
    }

    @ModifyExpressionValue(
            method = HANDLE_MOVE_PLAYER,
            at = {
                @At(value = "CONSTANT", args = "floatValue=100.0"),
                @At(value = "CONSTANT", args = "floatValue=300.0")
            },
            require = 0,
            expect = 2,
            allow = 2)
    private float localtime$movementBudgetPerStep(float vanillaBudget) {
        return AllowanceWindow.movementBudget(vanillaBudget, PlayerAllowance.recentAllowance(this.player));
    }

    /**
     * Unit W3c, rule R8: the vehicle's "moved too quickly" limit in {@code handleMoveVehicle}
     * ({@code if (d10 - d9 > 100.0 && !isSingleplayerOwner())}; javap of NeoForge 21.1.250: {@code ldc2_w 100.0d} at
     * offset 224, the only {@code 100.0} in the method), a squared distance from the vehicle's position at the last
     * connection tick, becomes {@code 100.0 * S * S} ({@link AllowanceWindow#vehicleBudget}): a client riding in a
     * field of S steps sends S vehicle packets per server tick. {@code require = 0} for the reason given above.
     */
    @ModifyExpressionValue(
            method = HANDLE_MOVE_VEHICLE,
            at = @At(value = "CONSTANT", args = "doubleValue=100.0"),
            require = 0,
            expect = 1,
            allow = 1)
    private double localtime$vehicleBudgetPerStep(double vanillaLimit) {
        return AllowanceWindow.vehicleBudget(vanillaLimit, PlayerAllowance.recentAllowance(this.player));
    }
}
