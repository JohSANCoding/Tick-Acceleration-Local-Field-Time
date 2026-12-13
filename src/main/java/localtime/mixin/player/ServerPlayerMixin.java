package localtime.mixin.player;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import localtime.step.player.AllowanceWindow;
import localtime.step.player.PlayerStepState;
import localtime.step.player.PlayerStepper;
import localtime.step.player.StepPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks {@code ServerPlayer.tick()} (the level path) and {@code doTick()} (the living step) so a covered player takes
 * its allowance of steps, and holds the player's {@link PlayerStepState}; the design is in {@link PlayerStepper}.
 * Each handler starts with a null check of that state, which exists only while a field covers the player, so without
 * fields that check is the whole cost. No target is a compiled lambda.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin extends Player implements StepPlayer {
    @Shadow
    private int spawnInvulnerableTime;

    private ServerPlayerMixin(Level level, BlockPos pos, float yRot, GameProfile profile) {
        super(level, pos, yRot, profile); // never called: a mixin's constructor is not merged
    }

    /**
     * The body of {@code Player.tick()}, which {@code ServerPlayer} overrides, for a living step run in a round. The
     * mixin extends {@code Player} so that {@code super.tick()} is the inherited method.
     */
    @Override
    public void localtime$livingStep() {
        super.tick();
    }

    @Unique
    private PlayerStepState localtime$state;

    /** Recent step allowances for the movement checks; null until the player's first covered tick. */
    @Unique
    private AllowanceWindow localtime$allowances;

    @Override
    public PlayerStepState localtime$stepState() {
        return this.localtime$state;
    }

    @Override
    public PlayerStepState localtime$stepStateOrCreate() {
        PlayerStepState s = this.localtime$state;
        if (s == null) {
            s = new PlayerStepState();
            this.localtime$state = s;
        }
        return s;
    }

    @Override
    public void localtime$clearStepState() {
        this.localtime$state = null;
    }

    @Override
    public void localtime$advanceSpawnInvulnerability() {
        this.spawnInvulnerableTime--;
    }

    @Override
    public AllowanceWindow localtime$allowances() {
        return this.localtime$allowances;
    }

    @Override
    public AllowanceWindow localtime$allowancesOrCreate() {
        AllowanceWindow w = this.localtime$allowances;
        if (w == null) {
            w = new AllowanceWindow();
            this.localtime$allowances = w;
        }
        return w;
    }

    @Unique
    private ServerPlayer localtime$self() {
        return (ServerPlayer) (Object) this;
    }

    /**
     * Head of {@code tick()}: commits the tick's decision, undoes the tick-counter increment on a 0-step tick and gives
     * an N-step player its slot in the extra rounds ({@link PlayerStepper#onLevelPath}).
     */
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void localtime$levelPathHead(CallbackInfo ci) {
        PlayerStepState s = this.localtime$state;
        if (s != null && !PlayerStepper.onLevelPath(localtime$self(), s)) {
            ci.cancel(); // a second level path in this server tick after a living step ran in a round
        }
    }

    /** The only {@code ServerPlayerGameMode.tick()} call in {@code tick()}: the first step's mining clock. */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;tick()V"),
            require = 1,
            allow = 1)
    private void localtime$stepMiningClock(ServerPlayerGameMode gameMode, Operation<Void> original) {
        // None on a 0-step tick; the mining-clock calls of steps 2 to N run in their rounds.
        if (this.localtime$state == null || PlayerStepper.stepsThisTick(localtime$self()) != 0) {
            original.call(gameMode);
        }
    }

    /** The only write of {@code spawnInvulnerableTime--} in {@code tick()}: skipped on a 0-step tick. */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayer;spawnInvulnerableTime:I"),
            require = 1,
            allow = 1)
    private void localtime$spawnInvulnerability(ServerPlayer self, int value, Operation<Void> original) {
        if (this.localtime$state == null || PlayerStepper.stepsThisTick(self) != 0) {
            original.call(self, value);
        }
    }

    /** The only write of {@code invulnerableTime--} in {@code tick()}: skipped on a 0-step tick. */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayer;invulnerableTime:I"),
            require = 1,
            allow = 1)
    private void localtime$hurtImmunity(ServerPlayer self, int value, Operation<Void> original) {
        if (this.localtime$state == null || PlayerStepper.stepsThisTick(self) != 0) {
            original.call(self, value);
        }
    }

    /**
     * The {@code super.tick()} call ({@code INVOKESPECIAL Player.tick()}) in {@code doTick()}: runs what the rounds
     * left of this tick's steps, normally only the last one, which is vanilla's own call.
     */
    @WrapOperation(
            method = "doTick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;tick()V"),
            require = 1,
            allow = 1)
    private void localtime$stepLivingSimulation(ServerPlayer self, Operation<Void> original) {
        PlayerStepState s = this.localtime$state;
        if (s == null) {
            original.call(self);
            return;
        }
        PlayerStepper.onLivingCall(self, s, () -> original.call(self));
    }

    /**
     * The first {@code tickCount} read in {@code doTick()}, the {@code % 20} location-advancement poll: for a covered
     * player it reads the server's tick count, so the poll fires every 20 server ticks at every rate.
     */
    @WrapOperation(
            method = "doTick()V",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayer;tickCount:I", ordinal = 0),
            require = 1,
            allow = 1)
    private int localtime$locationPollClock(ServerPlayer self, Operation<Integer> original) {
        PlayerStepState s = this.localtime$state;
        return s != null && PlayerStepper.pollsOnServerClock(self, s) ? self.server.getTickCount() : original.call(self);
    }
}
