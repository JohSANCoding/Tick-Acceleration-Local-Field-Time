package localfieldtime.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import localfieldtime.step.player.MiningProgress;
import localfieldtime.step.player.MiningTracker;
import localfieldtime.step.player.PlayerStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks {@code ServerPlayerGameMode} so server-side mining progress accumulates per mining-clock step
 * ({@link MiningTracker}, {@link MiningProgress}): one accumulator for the active break, one for the delayed break.
 * A break is tracked once a START, clock call or STOP for it happens while the player is covered
 * ({@link PlayerStepper#coveredThisTick}); an untracked break gets vanilla's values unchanged from every hook.
 * Each target occurs once in its method or slice; START is handled before STOP in {@code handleBlockBreakAction}.
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
    private static final String HANDLE = "handleBlockBreakAction(Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;"
            + "Lnet/minecraft/core/Direction;II)V";
    private static final String INCREMENT = "incrementDestroyProgress(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/core/BlockPos;I)F";
    private static final String GET_DESTROY_PROGRESS = "Lnet/minecraft/world/level/block/state/BlockState;"
            + "getDestroyProgress(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;"
            + "Lnet/minecraft/core/BlockPos;)F";

    @Shadow
    @Final
    protected ServerPlayer player;

    @Shadow
    protected ServerLevel level;

    @Shadow
    private int gameTicks;

    @Shadow
    private int destroyProgressStart;

    @Shadow
    private BlockPos destroyPos;

    @Shadow
    private int delayedTickStart;

    @Shadow
    private boolean isDestroyingBlock;

    @Shadow
    private boolean hasDelayedDestroy;

    /** This player's mining progress per mining-clock step. */
    @Unique
    private final MiningTracker localfieldtime$mining = new MiningTracker();

    /** Before the {@code PUTFIELD destroyProgressStart} (START): forgets the active break, as vanilla restarts. */
    @Inject(method = HANDLE,
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;destroyProgressStart:I"),
            require = 1,
            allow = 1)
    private void localfieldtime$startReset(CallbackInfo ci) {
        this.localfieldtime$mining.startReset();
    }

    /**
     * The first {@code getDestroyProgress} call (START), called once: a covered START of a block that is not mined
     * instantly seeds the active accumulator with this sample on the receiver's block type.
     */
    @WrapOperation(method = HANDLE, at = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS, ordinal = 0),
            require = 1, allow = 1)
    private float localfieldtime$startSample(BlockState state, Player who, BlockGetter getter, BlockPos pos,
            Operation<Float> original) {
        float sample = original.call(state, who, getter, pos);
        this.localfieldtime$mining.startSample(sample, state, this.player, this.gameTicks);
        return sample;
    }

    /** The second {@code getDestroyProgress} call (STOP), called once: keeps its sample and block type. */
    @WrapOperation(method = HANDLE, at = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS, ordinal = 1),
            require = 1, allow = 1)
    private float localfieldtime$stopSample(BlockState state, Player who, BlockGetter getter, BlockPos pos,
            Operation<Float> original) {
        float sample = original.call(state, who, getter, pos);
        this.localfieldtime$mining.keepSample(sample, state);
        return sample;
    }

    /**
     * After the only {@code PUTFIELD gameTicks} in {@code tick()}, before vanilla tests {@code hasDelayedDestroy}:
     * on a clock call that visits only the delayed break, samples a tracked active break once at this call's speed.
     * This is the mixin's one extra {@code getDestroyProgress} call; air or another block type abandons the tracking.
     */
    @Inject(method = "tick()V",
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;gameTicks:I", shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void localfieldtime$sampleActiveDuringDelay(CallbackInfo ci) {
        this.localfieldtime$mining.sampleActiveDuringDelay(this.hasDelayedDestroy, this.isDestroyingBlock, this.level,
                this.destroyPos, this.player, this.gameTicks);
    }

    /**
     * STOP's progress, the only float {@code STORE} between the second {@code getDestroyProgress} call and the
     * {@code 0.7F} constant (so no local slot is named): replaced, for a tracked break, by the accumulator plus the
     * mining slack before vanilla's test.
     */
    @ModifyVariable(method = HANDLE,
            at = @At("STORE"),
            slice = @Slice(
                    from = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS, ordinal = 1),
                    to = @At(value = "CONSTANT", args = "floatValue=0.7F")),
            ordinal = 0,
            require = 1,
            allow = 1)
    private float localfieldtime$stopValue(float vanilla) {
        return this.localfieldtime$mining.stopValue(vanilla, this.player, this.isDestroyingBlock, this.gameTicks,
                this.destroyProgressStart);
    }

    /** Before the {@code PUTFIELD delayedTickStart}, where STOP makes the active break the delayed one: hands over. */
    @Inject(method = HANDLE,
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;delayedTickStart:I"),
            require = 1,
            allow = 1)
    private void localfieldtime$handOver(CallbackInfo ci) {
        this.localfieldtime$mining.handOver();
    }

    /** The only {@code getDestroyProgress} call in {@code incrementDestroyProgress}: keeps the sample. */
    @ModifyExpressionValue(method = INCREMENT, at = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS),
            require = 1, allow = 1)
    private float localfieldtime$tickSample(float sample, @Local(argsOnly = true) BlockState state) {
        this.localfieldtime$mining.keepSample(sample, state);
        return sample;
    }

    /**
     * The only float {@code STORE} in {@code incrementDestroyProgress}: the accumulator's value replaces vanilla's for
     * the crack stage and the delayed break's test. Called only from {@code tick()}, for the delayed break if pending.
     */
    @ModifyVariable(method = INCREMENT, at = @At("STORE"), ordinal = 0, require = 1, allow = 1)
    private float localfieldtime$tickValue(float vanilla) {
        boolean delayed = this.hasDelayedDestroy;
        return this.localfieldtime$mining.tickValue(vanilla, this.player, delayed, this.gameTicks,
                delayed ? this.delayedTickStart : this.destroyProgressStart);
    }
}
