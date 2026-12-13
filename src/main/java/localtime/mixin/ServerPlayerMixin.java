package localtime.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import localtime.step.PlayerStepState;
import localtime.step.PlayerStepper;
import localtime.step.StepPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.Level;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The hooks of unit W3a in {@code ServerPlayer} (see {@link PlayerStepper} for the design), plus the per-player slot for
 * the {@link PlayerStepState}. Every injector targets a point that occurs exactly once in its method in NeoForge
 * 21.1.250 (confirmed with {@code javap -c} on the merged jar) and is declared with {@code require = 1, allow = 1}, so a
 * missing or duplicated target fails at startup. None targets a synthetic lambda. Each handler starts with a null check
 * of the player's state, which stays null until a field first covers the player: without fields that check is the
 * whole cost.
 *
 * <ol>
 * <li>{@link #localtime$levelPathHead}: head of {@code tick()} (the level path). Records that the level path ran this
 * server tick, makes the tick's decision final ({@link PlayerStepper#useDecision}: commit, or ordinary if the player
 * is no longer eligible) and, on a 0-step tick, undoes the tick counter increment {@code ServerLevel} has just
 * made.</li>
 * <li>{@link #localtime$stepMiningClock}: the {@code ServerPlayerGameMode.tick()} call in {@code tick()} (trace hook
 * S2), run once per earned step.</li>
 * <li>{@link #localtime$spawnInvulnerability} and {@link #localtime$hurtImmunity}: the writes of
 * {@code spawnInvulnerableTime--} and {@code invulnerableTime--} in {@code tick()}, skipped on a 0-step tick.</li>
 * <li>{@link #localtime$stepLivingSimulation}: the {@code super.tick()} call ({@code INVOKESPECIAL Player.tick()V}) in
 * {@code doTick()} (trace hook S1), run once per earned step, with {@link PlayerStepper#beforeExtraStep} before each
 * step after the first. It makes the decision final if the level path did not, and, if vanilla's level path advanced
 * the tick counter this tick, sets the counter to its snapshot value plus k before step k and leaves it at the snapshot
 * value plus the steps taken (plus 0 on a 0-step tick).</li>
 * <li>{@link #localtime$locationPollClock}: the only read of {@code tickCount} in {@code doTick()} (the
 * {@code tickCount % 20 == 0} test before {@code CriteriaTriggers.LOCATION.trigger}): for a player with a state it
 * reads the server's tick count instead, so that once-per-server-tick poll fires every 20 server ticks at every
 * rate.</li>
 * </ol>
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin implements StepPlayer {
    @Shadow
    private int spawnInvulnerableTime;

    @Unique
    private PlayerStepState localtime$state;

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
    public void localtime$advanceSpawnInvulnerability() {
        this.spawnInvulnerableTime--;
    }

    @Unique
    private ServerPlayer localtime$self() {
        return (ServerPlayer) (Object) this;
    }

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void localtime$levelPathHead(CallbackInfo ci) {
        PlayerStepState s = this.localtime$state;
        if (s != null) {
            PlayerStepper.onLevelPath(localtime$self(), s);
        }
    }

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;tick()V"),
            require = 1,
            allow = 1)
    private void localtime$stepMiningClock(ServerPlayerGameMode gameMode, Operation<Void> original) {
        if (this.localtime$state == null) {
            original.call(gameMode);
            return;
        }
        int steps = PlayerStepper.stepsThisTick(localtime$self());
        for (int i = 0; i < steps; i++) {
            original.call(gameMode);
        }
    }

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
        int steps = PlayerStepper.useDecision(self, s);
        if (steps == 1) {
            original.call(self);
            return;
        }
        boolean levelPath = PlayerStepper.levelPathRan(self, s);
        // The counter is set from its snapshot value only if vanilla's level path advanced it this tick.
        boolean counter = PlayerStepper.counterAdvanced(self, s, levelPath);
        int base = s.snapshotTickCount();
        if (steps <= 0) {
            if (counter) {
                self.tickCount = base;
            }
            return; // a 0-step tick: no living simulation; the rest of doTick still runs once
        }
        Level startLevel = self.level();
        if (counter) {
            self.tickCount = base + 1;
        }
        original.call(self);
        int taken = 1;
        for (int k = 2; k <= steps; k++) {
            if (!PlayerStepper.beforeExtraStep(self, startLevel, levelPath)) {
                break;
            }
            if (counter) {
                self.tickCount = base + k;
            }
            original.call(self);
            taken = k;
        }
        if (counter) {
            self.tickCount = base + taken;
        }
    }

    @WrapOperation(
            method = "doTick()V",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayer;tickCount:I", ordinal = 0),
            require = 1,
            allow = 1)
    private int localtime$locationPollClock(ServerPlayer self, Operation<Integer> original) {
        return this.localtime$state == null ? original.call(self) : self.server.getTickCount();
    }
}
