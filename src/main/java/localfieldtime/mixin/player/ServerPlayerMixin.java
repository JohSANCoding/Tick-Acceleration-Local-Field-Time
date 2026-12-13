package localfieldtime.mixin.player;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import localfieldtime.step.player.AllowanceWindow;
import localfieldtime.step.player.PlayerStepState;
import localfieldtime.step.player.PlayerStepper;
import localfieldtime.step.player.StepPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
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
    private ServerPlayerMixin(Level level, GameProfile profile) {
        super(level, profile); // never called: a mixin's constructor is not merged
    }

    /**
     * The body of {@code Player.tick()}, which {@code ServerPlayer} overrides, for a living step run in a round. The
     * mixin extends {@code Player} so that {@code super.tick()} is the inherited method.
     */
    @Override
    public void localfieldtime$livingStep() {
        super.tick();
    }

    @Shadow
    private float partialTimeSinceRestTick;

    @Override
    public float localfieldtime$restRemainder() {
        return this.partialTimeSinceRestTick;
    }

    @Override
    public void localfieldtime$setRestRemainder(float remainder) {
        this.partialTimeSinceRestTick = remainder;
    }

    @Unique
    private PlayerStepState localfieldtime$state;

    /** Recent step allowances for the movement checks; null until the player's first covered tick. */
    @Unique
    private AllowanceWindow localfieldtime$allowances;

    @Override
    public PlayerStepState localfieldtime$stepState() {
        return this.localfieldtime$state;
    }

    @Override
    public PlayerStepState localfieldtime$stepStateOrCreate() {
        PlayerStepState s = this.localfieldtime$state;
        if (s == null) {
            s = new PlayerStepState();
            this.localfieldtime$state = s;
        }
        return s;
    }

    @Override
    public void localfieldtime$clearStepState() {
        this.localfieldtime$state = null;
    }

    @Override
    public AllowanceWindow localfieldtime$allowances() {
        return this.localfieldtime$allowances;
    }

    @Override
    public AllowanceWindow localfieldtime$allowancesOrCreate() {
        AllowanceWindow w = this.localfieldtime$allowances;
        if (w == null) {
            w = new AllowanceWindow();
            this.localfieldtime$allowances = w;
        }
        return w;
    }

    @Unique
    private ServerPlayer localfieldtime$self() {
        return (ServerPlayer) (Object) this;
    }

    /**
     * Head of {@code tick()}: commits the tick's decision, undoes the tick-counter increment on a 0-step tick and gives
     * an N-step player its slot in the extra rounds ({@link PlayerStepper#onLevelPath}).
     */
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void localfieldtime$levelPathHead(CallbackInfo ci) {
        PlayerStepState s = this.localfieldtime$state;
        if (s != null && !PlayerStepper.onLevelPath(localfieldtime$self(), s)) {
            ci.cancel(); // a second level path in this server tick after a living step ran in a round
        }
    }

    /** The only {@code ServerPlayerGameMode.tick()} call in {@code tick()}: the first step's mining clock. */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;tick()V"),
            require = 1,
            allow = 1)
    private void localfieldtime$stepMiningClock(ServerPlayerGameMode gameMode, Operation<Void> original) {
        // None on a 0-step tick; the mining-clock calls of steps 2 to N run in their rounds.
        if (this.localfieldtime$state == null || PlayerStepper.stepsThisTick(localfieldtime$self()) != 0) {
            original.call(gameMode);
        }
    }

    /** The only write of {@code invulnerableTime--} in {@code tick()}: skipped on a 0-step tick. */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayer;invulnerableTime:I"),
            require = 1,
            allow = 1)
    private void localfieldtime$hurtImmunity(ServerPlayer self, int value, Operation<Void> original) {
        if (this.localfieldtime$state == null || PlayerStepper.stepsThisTick(self) != 0) {
            original.call(self, value);
        }
    }

    /**
     * The {@code super.tick()} call ({@code INVOKESPECIAL Player.tick()}) in {@code doTick()}: runs what the rounds
     * left of this tick's steps, normally only the last one, which is vanilla's own call. The per-step work vanilla
     * runs after it (food, play statistics) is the last such step's; the earlier steps get theirs from the mod.
     */
    @WrapOperation(
            method = "doTick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;tick()V"),
            require = 1,
            allow = 1)
    private void localfieldtime$stepLivingSimulation(ServerPlayer self, Operation<Void> original) {
        PlayerStepState s = this.localfieldtime$state;
        if (s == null) {
            original.call(self);
            return;
        }
        PlayerStepper.onLivingCall(self, s, () -> original.call(self));
    }

    /**
     * The only {@code FoodData.tick} call in {@code doTick()}, part of the per-step work right after
     * {@code Player.tick()}: skipped when this call ran no living step (the steps' own work ran with them).
     */
    @WrapWithCondition(
            method = "doTick()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/food/FoodData;tick(Lnet/minecraft/server/level/ServerPlayer;)V"),
            require = 1,
            allow = 1)
    private boolean localfieldtime$foodAfterStep(FoodData food, ServerPlayer self) {
        PlayerStepState s = this.localfieldtime$state;
        return s == null || s.vanillaTail();
    }

    /** The six {@code awardStat(Identifier)} calls in {@code doTick()}: the per-step statistics, as the food tick. */
    @WrapWithCondition(
            method = "doTick()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;awardStat(Lnet/minecraft/resources/Identifier;)V"),
            require = 6,
            allow = 6)
    private boolean localfieldtime$statsAfterStep(ServerPlayer self, Identifier stat) {
        PlayerStepState s = this.localfieldtime$state;
        return s == null || s.vanillaTail();
    }

    /** The three writes of NeoForge's time-since-rest remainder in {@code doTick()}, as the food tick. */
    @WrapWithCondition(
            method = "doTick()V",
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
                    target = "Lnet/minecraft/server/level/ServerPlayer;partialTimeSinceRestTick:F"),
            require = 3,
            allow = 3)
    private boolean localfieldtime$restRemainderAfterStep(ServerPlayer self, float value) {
        PlayerStepState s = this.localfieldtime$state;
        return s == null || s.vanillaTail();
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
    private int localfieldtime$locationPollClock(ServerPlayer self, Operation<Integer> original) {
        PlayerStepState s = this.localfieldtime$state;
        return s != null && PlayerStepper.pollsOnServerClock(self, s)
                ? self.level().getServer().getTickCount()
                : original.call(self);
    }
}
