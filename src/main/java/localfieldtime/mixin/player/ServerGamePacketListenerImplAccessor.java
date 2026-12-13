package localfieldtime.mixin.player;

import localfieldtime.step.player.FirstGoodPosition;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the position {@code ServerGamePacketListenerImpl.tickPlayer} restores right after {@code doTick}
 * ({@code absSnapTo(firstGoodX, firstGoodY, firstGoodZ, ...)}), for {@link FirstGoodPosition}: each extra local step
 * of a player starts from there. A missing private field fails at startup.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public interface ServerGamePacketListenerImplAccessor extends FirstGoodPosition {
    @Accessor("firstGoodX")
    double localfieldtime$firstGoodX();

    @Accessor("firstGoodY")
    double localfieldtime$firstGoodY();

    @Accessor("firstGoodZ")
    double localfieldtime$firstGoodZ();

    /**
     * The teleport counter, incremented by every {@code teleport(...)}; {@link localfieldtime.compat.irons.IronsBridge}
     * compares it around a driven step to see whether the step teleported the player.
     */
    @Accessor("awaitingTeleport")
    int localfieldtime$awaitingTeleport();
}
