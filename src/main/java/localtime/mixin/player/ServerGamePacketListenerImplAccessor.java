package localtime.mixin.player;

import localtime.step.player.FirstGoodPosition;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the position {@code ServerGamePacketListenerImpl.tick} restores right after {@code doTick}
 * ({@code absMoveTo(firstGoodX, firstGoodY, firstGoodZ, ...)}), for {@link FirstGoodPosition}: each extra local step
 * of a player starts from there. A missing private field fails at startup.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public interface ServerGamePacketListenerImplAccessor extends FirstGoodPosition {
    @Accessor("firstGoodX")
    double localtime$firstGoodX();

    @Accessor("firstGoodY")
    double localtime$firstGoodY();

    @Accessor("firstGoodZ")
    double localtime$firstGoodZ();

    /**
     * The teleport counter, incremented by every {@code teleport(...)}; {@link localtime.compat.irons.IronsBridge}
     * compares it around a driven step to see whether the step teleported the player.
     */
    @Accessor("awaitingTeleport")
    int localtime$awaitingTeleport();
}
