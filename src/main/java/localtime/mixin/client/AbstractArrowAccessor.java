package localtime.mixin.client;

import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Unit W6a: read access to {@code AbstractArrow.inGround} ({@code protected boolean}, confirmed with {@code javap} on
 * NeoForge 21.1.250), so an arrow stuck in a block is not drawn ahead along its velocity (rule C4). A missing field
 * fails at startup. Client only (listed under {@code "client"}).
 */
@Mixin(AbstractArrow.class)
public interface AbstractArrowAccessor {
    @Accessor("inGround")
    boolean localtime$inGround();
}
