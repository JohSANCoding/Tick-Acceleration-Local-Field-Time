package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.AllowanceWindow;
import localtime.step.MiningProgress;
import localtime.step.PlayerStepper;
import localtime.step.StepPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W3d, rules M1 to M5: server-side mining progress accumulated per mining-clock step ({@link MiningProgress}), one
 * accumulator for the active break and one for the delayed break. A break is <em>tracked</em> once a START, a
 * mining-clock call or a STOP for it happens while the player has a covered decision
 * ({@link PlayerStepper#coveredThisTick}); a break that is never tracked keeps vanilla's values exactly (every hook
 * returns vanilla's value unchanged). A tracked break stays on its accumulator until it ends, even if the player leaves
 * the field (rule M5, the simpler of the two options); a break that becomes tracked mid-way starts from vanilla's
 * current value ({@link MiningProgress#startFrom}), so nothing jumps.
 *
 * <p>Hooks (NeoForge 21.1.250, each target confirmed with {@code javap -c -l} on the merged jar; every one occurs exactly
 * once in its method and is declared {@code require = 1, allow = 1}):
 * <ol>
 * <li>{@link #localtime$startReset}: {@code @Inject} before the {@code PUTFIELD destroyProgressStart} in
 * {@code handleBlockBreakAction} (START, offset 231): the active break is forgotten (vanilla restarts its count).</li>
 * <li>{@link #localtime$startSample}: {@code @ModifyExpressionValue} on the first
 * {@code BlockState.getDestroyProgress} call in {@code handleBlockBreakAction} (START, offset 331): a covered START of a
 * block that is not instantly mined seeds the active accumulator with that sample (vanilla's {@code + 1}).</li>
 * <li>{@link #localtime$stopSample}: {@code @ModifyExpressionValue} on the second {@code getDestroyProgress} call
 * (STOP, offset 533): keeps STOP's own sample (rule M3: STOP calls it no extra time).</li>
 * <li>{@link #localtime$stopValue}: {@code @ModifyVariable} at the store of STOP's progress {@code f1} (the only
 * {@code FSTORE} to local slot 9, offset 542): replaced by the accumulator, plus the W3b slack (rule M4), before
 * vanilla's {@code >= 0.7F} test.</li>
 * <li>{@link #localtime$handOver}: {@code @Inject} before the {@code PUTFIELD delayedTickStart} (offset 612), where
 * STOP turns the active break into the delayed one: the accumulator is handed over (rule M5).</li>
 * <li>{@link #localtime$tickSample}: {@code @ModifyExpressionValue} on the {@code getDestroyProgress} call in
 * {@code incrementDestroyProgress} (offset 21): keeps the sample of this mining-clock call.</li>
 * <li>{@link #localtime$tickValue}: {@code @ModifyVariable} at the store of its progress {@code f} (the method's only
 * float local and only {@code FSTORE}, offset 30): the sample is added to the break's accumulator, whose value
 * replaces vanilla's for the crack stage and for the delayed break's {@code >= 1.0F} test. The method is only called
 * from {@code tick()}: for the delayed break while {@code hasDelayedDestroy}, otherwise for the active one.</li>
 * </ol>
 * This replaces unit W3b's hook (the modified second {@code gameTicks} read at STOP), which read
 * {@code getDestroyProgress} once more per STOP.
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
    private int gameTicks;

    @Shadow
    private int destroyProgressStart;

    @Shadow
    private int delayedTickStart;

    @Shadow
    private boolean isDestroyingBlock;

    @Shadow
    private boolean hasDelayedDestroy;

    /** The active break's accumulated progress. */
    @Unique
    private final MiningProgress localtime$active = new MiningProgress();

    /** The delayed break's accumulated progress. */
    @Unique
    private final MiningProgress localtime$delayed = new MiningProgress();

    /** The sample just read by the hooked {@code getDestroyProgress} call, for the store that follows it. */
    @Unique
    private float localtime$sample;

    @Inject(method = HANDLE,
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;destroyProgressStart:I"),
            require = 1,
            allow = 1)
    private void localtime$startReset(CallbackInfo ci) {
        this.localtime$active.reset();
    }

    @ModifyExpressionValue(method = HANDLE, at = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS, ordinal = 0),
            require = 1, allow = 1)
    private float localtime$startSample(float sample) {
        if (sample < MiningProgress.COMPLETE_THRESHOLD && PlayerStepper.coveredThisTick(this.player)) {
            this.localtime$active.seed(sample);
        }
        return sample;
    }

    @ModifyExpressionValue(method = HANDLE, at = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS, ordinal = 1),
            require = 1, allow = 1)
    private float localtime$stopSample(float sample) {
        this.localtime$sample = sample;
        return sample;
    }

    @ModifyVariable(method = HANDLE, at = @At("STORE"), index = 9, require = 1, allow = 1)
    private float localtime$stopValue(float vanilla) {
        float sample = this.localtime$sample;
        MiningProgress progress = this.localtime$active;
        if (!this.isDestroyingBlock || !progress.isTracked()) {
            if (!PlayerStepper.coveredThisTick(this.player)) {
                return vanilla; // untracked and not covered: vanilla's value; no slack (the allowance is 1)
            }
            // Tracking starts here, from vanilla's own value (the same product).
            progress.startFrom(sample, this.gameTicks - this.destroyProgressStart + 1);
        }
        float value = progress.value();
        int allowance = PlayerStepper.stepsThisTick(this.player);
        if (AllowanceWindow.miningSlack(allowance) > 0 && value < MiningProgress.STOP_THRESHOLD) {
            int tick = this.player.server.getTickCount();
            AllowanceWindow window = ((StepPlayer) this.player).localtime$allowancesOrCreate();
            int slack = window.takeMiningSlack(tick, allowance, progress, sample);
            if (slack > 0) {
                value = progress.valueWith(sample, slack);
            }
        }
        return value;
    }

    @Inject(method = HANDLE,
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayerGameMode;delayedTickStart:I"),
            require = 1,
            allow = 1)
    private void localtime$handOver(CallbackInfo ci) {
        this.localtime$delayed.copyFrom(this.localtime$active);
    }

    @ModifyExpressionValue(method = INCREMENT, at = @At(value = "INVOKE", target = GET_DESTROY_PROGRESS),
            require = 1, allow = 1)
    private float localtime$tickSample(float sample) {
        this.localtime$sample = sample;
        return sample;
    }

    @ModifyVariable(method = INCREMENT, at = @At("STORE"), ordinal = 0, require = 1, allow = 1)
    private float localtime$tickValue(float vanilla) {
        boolean delayed = this.hasDelayedDestroy;
        MiningProgress progress = delayed ? this.localtime$delayed : this.localtime$active;
        float sample = this.localtime$sample;
        if (progress.isTracked()) {
            progress.add(sample);
            return progress.value();
        }
        if (PlayerStepper.coveredThisTick(this.player)) {
            int start = delayed ? this.delayedTickStart : this.destroyProgressStart;
            progress.startFrom(sample, this.gameTicks - start + 1); // vanilla's value, from now on per step
            return progress.value();
        }
        return vanilla;
    }
}
