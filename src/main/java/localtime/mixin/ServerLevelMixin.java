package localtime.mixin;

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
 * The two hooks of unit W1b in {@code ServerLevel.tick(BooleanSupplier)}, plus the per-level slot for the
 * {@link LevelStepper}. Both injectors target a call site that occurs exactly once in {@code ServerLevel} of
 * NeoForge 21.1.250 and are declared with {@code require = 1, allow = 1}, so a missing or duplicated target fails at
 * startup instead of silently doing nothing. Neither targets a synthetic lambda.
 *
 * <ol>
 * <li>{@link #localtime$wrapEntityLoop}: the consumer passed to {@code EntityTickList.forEach} (vanilla's entity loop).
 * While the level has a stepper, the stepper's round-one consumer replaces it and calls vanilla's consumer for every
 * entity it does not skip. Otherwise vanilla's consumer is passed through unchanged.</li>
 * <li>{@link #localtime$runExtraRounds}: right after the {@code tickBlockEntities()} call, which is the last vanilla
 * phase of the level tick that steps things; rounds 2 and up run there.</li>
 * </ol>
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
        return stepper == null ? vanilla : stepper.wrapEntityLoop(vanilla);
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
}
