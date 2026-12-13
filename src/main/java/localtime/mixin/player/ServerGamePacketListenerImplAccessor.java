package localtime.mixin.player;

import localtime.step.player.FirstGoodPosition;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the position {@code ServerGamePacketListenerImpl.tick} restores right after {@code doTick}
 * ({@code absMoveTo(firstGoodX, firstGoodY, firstGoodZ, ...)}), for {@link FirstGoodPosition}: each extra
 * local step of a player starts from there. The three private fields exist once each in NeoForge 21.1.250 (confirmed
 * with {@code javap}); a missing field fails at startup.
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
     * Unit W7a, review fix 1: the teleport counter, incremented by every {@code teleport(...)} (vanilla source of
     * 1.21.1: {@code ++this.awaitingTeleport}); {@link localtime.compat.irons.IronsBridge} compares it around a driven
     * step to see whether the step teleported the player.
     */
    @Accessor("awaitingTeleport")
    int localtime$awaitingTeleport();
}
