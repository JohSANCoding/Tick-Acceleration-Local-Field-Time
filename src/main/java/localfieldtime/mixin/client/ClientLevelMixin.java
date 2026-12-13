package localfieldtime.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.Consumer;
import localfieldtime.client.LocalPlayerClock;
import localfieldtime.client.entity.EntityPresentation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Client hooks in {@code ClientLevel}: other entities' relative clocks, and world time kept at the server's pace.
 * Client only.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    /**
     * The consumer passed to the only {@code EntityTickList.forEach} call in {@code tickEntities()}. Vanilla's consumer
     * keeps its removed, passenger and frozen checks and crash guard; it is returned unchanged when no field is known,
     * otherwise wrapped to be called 0, 1 or more times per governed root.
     */
    @ModifyArg(
            method = "tickEntities()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"),
            require = 1,
            allow = 1)
    private Consumer<Entity> localfieldtime$wrapEntityLoop(Consumer<Entity> vanilla) {
        return EntityPresentation.wrapEntityLoop((ClientLevel) (Object) this, vanilla);
    }

    /**
     * The only call of the private {@code tickTime()} in {@code tick}, inside vanilla's {@code runsNormally()} check:
     * run {@code 4 / clientRate} times per client tick on average, so world time keeps the server's pace.
     */
    @WrapOperation(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;tickTime()V"),
            require = 1,
            allow = 1)
    private void localfieldtime$worldTimeOnServerClock(ClientLevel self, Operation<Void> original) {
        for (int i = LocalPlayerClock.worldTimeCalls(); i > 0; i--) {
            original.call(self);
        }
    }
}
