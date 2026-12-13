package localfieldtime.step.player;

/**
 * Read access to the position {@code ServerGamePacketListenerImpl.tickPlayer} restores right after {@code doTick}:
 * each extra living step of a player starts from there. Implemented through
 * {@code ServerGamePacketListenerImplAccessor}.
 */
public interface FirstGoodPosition {
    double localfieldtime$firstGoodX();

    double localfieldtime$firstGoodY();

    double localfieldtime$firstGoodZ();
}
