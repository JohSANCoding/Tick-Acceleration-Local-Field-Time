package localtime.mixin.client;

import java.util.function.Consumer;
import localtime.client.entity.EntityPresentation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Unit W6a, hook H1 (rules C1 to C3): the consumer passed to the single {@code EntityTickList.forEach} call in
 * {@code ClientLevel.tickEntities()} (javap of NeoForge 21.1.250: offset 24, the only call of that method in the class).
 * {@link EntityPresentation#wrapEntityLoop} returns vanilla's consumer ({@code lambda$tickEntities$4}, which keeps
 * vanilla's removed, passenger and frozen checks and crash guard) unchanged when the client knows no field, or a
 * consumer that calls it 0, 1 or more times per governed root. Client only (listed under {@code "client"}).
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
}
