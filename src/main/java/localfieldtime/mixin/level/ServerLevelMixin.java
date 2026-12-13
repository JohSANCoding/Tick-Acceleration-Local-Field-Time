package localfieldtime.mixin.level;

import java.util.function.Consumer;
import localfieldtime.step.LevelStepper;
import localfieldtime.step.StepLevel;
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
 * Hooks {@code ServerLevel}'s entity loop, entity dispatch and the point after {@code tickBlockEntities()} where the
 * extra rounds run, and holds the level's {@link LevelStepper}. Every target occurs once in {@code ServerLevel}; none
 * is a compiled lambda. Without a stepper every handler is one null check and vanilla's path.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin implements StepLevel {
    @Shadow
    @Final
    EntityTickList entityTickList;

    @Unique
    private LevelStepper localfieldtime$stepper;

    @Shadow
    private boolean shouldDiscardEntity(Entity entity) {
        throw new AssertionError("shadow");
    }

    /**
     * The consumer passed to the only {@code EntityTickList.forEach} in {@code tick}: the stepper's round-one consumer
     * replaces it and calls vanilla's for every entity it does not skip.
     */
    @ModifyArg(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"),
            require = 1,
            allow = 1)
    private Consumer<Entity> localfieldtime$wrapEntityLoop(Consumer<Entity> vanilla) {
        LevelStepper stepper = this.localfieldtime$stepper;
        return stepper == null ? vanilla : stepper.entities().wrapEntityLoop(vanilla);
    }

    /** Right after the {@code tickBlockEntities()} call, the last phase of the level tick that steps things. */
    @Inject(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;tickBlockEntities()V",
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void localfieldtime$runExtraRounds(CallbackInfo ci) {
        LevelStepper stepper = this.localfieldtime$stepper;
        if (stepper != null) {
            stepper.runExtraRounds();
        }
    }

    /**
     * Head of {@code tickNonPassenger}, whose only vanilla caller is the entity loop after its despawn and vehicle
     * checks. With {@link #localfieldtime$guardPassenger} the only place a step is allowed, refused or recorded; a
     * refusal also withholds the riders. Applies to any caller, another mod included, while this tick's plans exist.
     */
    @Inject(
            method = "tickNonPassenger(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void localfieldtime$guardRoot(Entity entity, CallbackInfo ci) {
        LevelStepper stepper = this.localfieldtime$stepper;
        if (stepper != null && !stepper.entities().mayTickNonPassenger(entity)) {
            ci.cancel();
        }
    }

    /**
     * Head of the private {@code tickPassenger}, which ticks one passenger and then, recursively, its own: the same
     * rule as for a root.
     */
    @Inject(
            method = "tickPassenger(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void localfieldtime$guardPassenger(Entity vehicle, Entity passenger, CallbackInfo ci) {
        LevelStepper stepper = this.localfieldtime$stepper;
        if (stepper != null && !stepper.entities().mayStepPassenger(vehicle, passenger)) {
            ci.cancel();
        }
    }

    @Override
    public LevelStepper localfieldtime$stepper() {
        return this.localfieldtime$stepper;
    }

    @Override
    public void localfieldtime$setStepper(LevelStepper stepper) {
        this.localfieldtime$stepper = stepper;
    }

    @Override
    public boolean localfieldtime$shouldDiscard(Entity entity) {
        return shouldDiscardEntity(entity);
    }

    @Override
    public boolean localfieldtime$isInTickList(Entity entity) {
        return entityTickList.contains(entity);
    }

    @Override
    public void localfieldtime$forEachInTickList(Consumer<Entity> action) {
        entityTickList.forEach(action);
    }
}
