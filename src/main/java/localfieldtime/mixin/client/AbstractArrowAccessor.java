package localfieldtime.mixin.client;

import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the protected field {@code AbstractArrow.inGround}, so an arrow stuck in a block is not drawn ahead
 * along its velocity. A missing field fails at startup. Client only.
 */
@Mixin(AbstractArrow.class)
public interface AbstractArrowAccessor {
    @Accessor("inGround")
    boolean localfieldtime$inGround();
}
