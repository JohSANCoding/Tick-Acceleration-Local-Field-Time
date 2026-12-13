package localfieldtime.mixin.client;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Access to the protected {@code AbstractArrow.isInGround()} (synced entity data), so an arrow stuck in a block is
 * not drawn ahead along its velocity. A missing method fails at startup. Client only.
 */
@Mixin(AbstractArrow.class)
public interface AbstractArrowAccessor {
    @Invoker("isInGround")
    boolean localfieldtime$inGround();
}
