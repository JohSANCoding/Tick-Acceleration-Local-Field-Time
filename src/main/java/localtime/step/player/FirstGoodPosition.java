package localtime.step.player;

/**
 * Read access to the position {@code ServerGamePacketListenerImpl.tick} restores right after {@code doTick}
 * ({@code absMoveTo(firstGoodX, firstGoodY, firstGoodZ, ...)}): each extra local step of a player starts from there.
 * Implemented by every {@code ServerGamePacketListenerImpl} through the accessor mixin
 * {@code localtime.mixin.player.ServerGamePacketListenerImplAccessor}, which extends it.
 */
public interface FirstGoodPosition {
    double localtime$firstGoodX();

    double localtime$firstGoodY();

    double localtime$firstGoodZ();
}
