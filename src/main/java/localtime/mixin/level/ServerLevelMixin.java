package localtime.mixin.level;

import java.util.function.Consumer;
import localtime.step.LevelStepper;
import localtime.step.StepLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The four hooks of unit W1b in {@code ServerLevel}, plus the per-level slot for the {@link LevelStepper}. Every
 * injector targets a point that occurs exactly once in {@code ServerLevel} of NeoForge 21.1.250 and is declared with
 * {@code require = 1, allow = 1}, so a missing or duplicated target fails at startup instead of silently doing nothing.
 * None targets a synthetic lambda.
 *
 * <ol>
 * <li>{@link #localtime$wrapEntityLoop}: the consumer passed to {@code EntityTickList.forEach} (vanilla's entity loop)
 * in {@code tick(BooleanSupplier)}. While the level has a stepper, the stepper's round-one consumer replaces it and
 * calls vanilla's consumer for every entity it does not skip. Otherwise vanilla's consumer is passed through
 * unchanged.</li>
 * <li>{@link #localtime$runExtraRounds}: right after the {@code tickBlockEntities()} call in
 * {@code tick(BooleanSupplier)}, which is the last vanilla phase of the level tick that steps things; rounds 2 and up
 * run there.</li>
 * <li>{@link #localtime$guardRoot}: the head of the public {@code tickNonPassenger(Entity)}, which ticks one root and
 * then its passengers. Its only vanilla caller is the entity loop's per-entity body, after the despawn check and the
 * vehicle check, so this is where vanilla really dispatches a root. While the level has a stepper, the stepper decides
 * whether this entity may step now (entitlement and round) and records the step; a refusal cancels the call, which also
 * withholds the entity's riders. Any other caller (another mod) is subject to the same rule. Without a stepper the
 * handler is one null check.</li>
 * <li>{@link #localtime$guardPassenger}: the head of the private {@code tickPassenger(Entity, Entity)}, which ticks one
 * passenger and then, recursively, its own passengers. The same rule as for a root, after vanilla's own early exits;
 * a refusal cancels the call, which also withholds the passenger's own riders. Without a stepper the handler is one
 * null check.</li>
 * </ol>
 * These two are the only places where a step of an entity is allowed, refused or recorded.
 *
 * <p>Scope of the two guards: they apply to any caller of {@code tickNonPassenger} or {@code tickPassenger} (vanilla or
 * another mod) while this tick's plans exist, that is from {@code LevelStepper.beginTick} until the end of
 * {@code LevelStepper.runExtraRounds} (or until the next {@code beginTick} if the level did not tick entities).
 * Afterwards no entity has a plan and every call is vanilla's. While the game is not running normally at the snapshot
 * ({@code /tick freeze}) no plan is made, so every call that tick is vanilla's.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin implements StepLevel {
    @Shadow
    @Final
    EntityTickList entityTickList;

    @Unique
    private LevelStepper localtime$stepper;

    @Shadow
    private boolean shouldDiscardEntity(Entity entity) {
        throw new AssertionError("shadow");
    }

    @ModifyArg(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"),
            require = 1,
            allow = 1)
    private Consumer<Entity> localtime$wrapEntityLoop(Consumer<Entity> vanilla) {
        LevelStepper stepper = this.localtime$stepper;
        return stepper == null ? vanilla : stepper.entities().wrapEntityLoop(vanilla);
    }

    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;tickBlockEntities()V",
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void localtime$runExtraRounds(CallbackInfo ci) {
        LevelStepper stepper = this.localtime$stepper;
        if (stepper != null) {
            stepper.runExtraRounds();
        }
    }

    @Inject(
            method = "tickNonPassenger(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void localtime$guardRoot(Entity entity, CallbackInfo ci) {
        LevelStepper stepper = this.localtime$stepper;
        if (stepper != null && !stepper.entities().mayTickNonPassenger(entity)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "tickPassenger(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void localtime$guardPassenger(Entity vehicle, Entity passenger, CallbackInfo ci) {
        LevelStepper stepper = this.localtime$stepper;
        if (stepper != null && !stepper.entities().mayStepPassenger(vehicle, passenger)) {
            ci.cancel();
        }
    }

    @Override
    public LevelStepper localtime$stepper() {
        return this.localtime$stepper;
    }

    @Override
    public void localtime$setStepper(LevelStepper stepper) {
        this.localtime$stepper = stepper;
    }

    @Override
    public boolean localtime$shouldDiscard(Entity entity) {
        return shouldDiscardEntity(entity);
    }

    @Override
    public boolean localtime$isInTickList(Entity entity) {
        return entityTickList.contains(entity);
    }

    @Override
    public void localtime$forEachInTickList(Consumer<Entity> action) {
        entityTickList.forEach(action);
    }
}
