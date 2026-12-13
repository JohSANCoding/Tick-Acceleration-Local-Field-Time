package localtime.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import localtime.step.AllowanceWindow;
import localtime.step.PlayerStepState;
import localtime.step.PlayerStepper;
import localtime.step.StepPlayer;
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
 * The hooks of unit W3a in {@code ServerPlayer} (see {@link PlayerStepper} for the design), plus the per-player slot for
 * the {@link PlayerStepState}. Every injector targets a point that occurs exactly once in its method in NeoForge
 * 21.1.250 (confirmed with {@code javap -c} on the merged jar) and is declared with {@code require = 1, allow = 1}, so a
 * missing or duplicated target fails at startup. None targets a synthetic lambda. Each handler starts with a null check
 * of the player's state, which is null until a field covers the player and again from the first tick after it is no
 * longer covered: without fields that check is the whole cost.
 *
 * <ol>
 * <li>{@link #localtime$levelPathHead}: head of {@code tick()} (the level path), cancellable. Makes the tick's decision
 * final ({@link PlayerStepper#useDecision}: commit, or ordinary if the player is no longer eligible), records that the
 * level path ran this server tick, on a 0-step tick undoes the tick counter increment {@code ServerLevel} has just
 * made, and on an N-step tick (N >= 2) gives the player its slot in the level's extra rounds (unit W3d). It cancels
 * {@code tick()} only for a second level path in the same server tick after a living step already ran in a round
 * ({@link PlayerStepper#onLevelPath}).</li>
 * <li>{@link #localtime$stepMiningClock}: the {@code ServerPlayerGameMode.tick()} call in {@code tick()} (trace hook
 * S2): one call ({@code L_1}), none on a 0-step tick; the calls of later steps run in their rounds (unit W3d).</li>
 * <li>{@link #localtime$spawnInvulnerability} and {@link #localtime$hurtImmunity}: the writes of
 * {@code spawnInvulnerableTime--} and {@code invulnerableTime--} in {@code tick()}, skipped on a 0-step tick.</li>
 * <li>{@link #localtime$stepLivingSimulation}: the {@code super.tick()} call ({@code INVOKESPECIAL Player.tick()V}) in
 * {@code doTick()} (trace hook S1). It makes the decision final if the level path did not and runs what the level's
 * rounds left of this tick's steps ({@link PlayerStepper#runConnection}): normally only the last living step, which is
 * this call; all N steps if the level path did not run; nothing if a stop ended the tick's items after a living step.
 * If vanilla's level path advanced the tick counter this tick, it leaves the counter at the snapshot value plus the
 * steps taken (plus 0 on a 0-step tick). In a tick without a covered decision it runs the one ordinary step and then
 * drops the player's state (both paths of the tick are done with it).</li>
 * <li>{@link #localtime$livingStep}: not an injector; the {@code Player.tick()} body for a living step run in a round
 * (the mixin extends {@code Player} so that {@code super.tick()} is the inherited method).</li>
 * <li>{@link #localtime$locationPollClock}: the only read of {@code tickCount} in {@code doTick()} (the
 * {@code tickCount % 20 == 0} test before {@code CriteriaTriggers.LOCATION.trigger}): in a tick whose decision was made
 * for a covered player it reads the server's tick count instead, so that once-per-server-tick poll fires every 20
 * server ticks at every rate; otherwise vanilla's own value.</li>
 * </ol>
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin extends Player implements StepPlayer {
    @Shadow
    private int spawnInvulnerableTime;

    private ServerPlayerMixin(Level level, BlockPos pos, float yRot, GameProfile profile) {
        super(level, pos, yRot, profile); // never called: a mixin's constructor is not merged
    }

    /** The body of {@code Player.tick()}, which {@code ServerPlayer} overrides (unit W3d, rule P3). */
    @Override
    public void localtime$livingStep() {
        super.tick();
    }

    @Unique
    private PlayerStepState localtime$state;

    /** Recent step allowances (unit W3b, rule V1); null until the player's first covered tick. */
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

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void localtime$levelPathHead(CallbackInfo ci) {
        PlayerStepState s = this.localtime$state;
        if (s != null && !PlayerStepper.onLevelPath(localtime$self(), s)) {
            ci.cancel(); // a second level path in this server tick after a living step ran in a round
        }
    }

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;tick()V"),
            require = 1,
            allow = 1)
    private void localtime$stepMiningClock(ServerPlayerGameMode gameMode, Operation<Void> original) {
        // L_1's mining-clock call: none on a 0-step tick; the calls of L_2 .. L_N run in their rounds (W3d, rule P5).
        if (this.localtime$state == null || PlayerStepper.stepsThisTick(localtime$self()) != 0) {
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
        if (PlayerStepper.droppable(self, s)) {
            // No covered decision this tick: ordinary (one step), and both paths of this tick are done with the state.
            original.call(self);
            this.localtime$state = null;
            return;
        }
        int steps = PlayerStepper.useDecision(self, s);
        PlayerStepper.recordAllowance(self, steps);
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
        // W3d: what the level's rounds left of this tick's items (normally only P_N, vanilla's own call).
        int taken = PlayerStepper.runConnection(self, s, steps, levelPath, counter, () -> original.call(self));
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
        PlayerStepState s = this.localtime$state;
        return s != null && PlayerStepper.pollsOnServerClock(self, s) ? self.server.getTickCount() : original.call(self);
    }
}
