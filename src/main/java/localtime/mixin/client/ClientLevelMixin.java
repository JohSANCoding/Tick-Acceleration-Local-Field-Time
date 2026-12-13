package localtime.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.Consumer;
import localtime.client.LocalPlayerClock;
import localtime.client.entity.EntityPresentation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Client hooks in {@code ClientLevel}. Client only (listed under {@code "client"}).
 *
 * <ul>
 *   <li>Unit W6a, hook H1 (rules C1 to C3; relative to the client's clock since W3b, rule C2): the consumer passed to
 *       the single {@code EntityTickList.forEach} call in {@code ClientLevel.tickEntities()} (javap of NeoForge
 *       21.1.250: offset 24, the only call of that method in the class). {@link EntityPresentation#wrapEntityLoop}
 *       returns vanilla's consumer ({@code lambda$tickEntities$4}, which keeps vanilla's removed, passenger and frozen
 *       checks and crash guard) unchanged when the client knows no field, or a consumer that calls it 0, 1 or more
 *       times per governed root.</li>
 *   <li>Unit W3b, rule C4: the single call of the private {@code tickTime()} in {@code tick(BooleanSupplier)} (javap:
 *       offset 18, inside vanilla's {@code runsNormally()} check) runs {@link LocalPlayerClock#worldTimeCalls} times:
 *       {@code 4 / clientRate} per client tick on average, so world time keeps the server's pace.</li>
 * </ul>
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @ModifyArg(
            method = "tickEntities()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"),
            require = 1,
            allow = 1)
    private Consumer<Entity> localtime$wrapEntityLoop(Consumer<Entity> vanilla) {
        return EntityPresentation.wrapEntityLoop((ClientLevel) (Object) this, vanilla);
    }

    @WrapOperation(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;tickTime()V"),
            require = 1,
            allow = 1)
    private void localtime$worldTimeOnServerClock(ClientLevel self, Operation<Void> original) {
        for (int i = LocalPlayerClock.worldTimeCalls(); i > 0; i--) {
            original.call(self);
        }
    }
}
