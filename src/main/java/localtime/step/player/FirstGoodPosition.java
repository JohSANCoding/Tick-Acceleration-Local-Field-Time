package localtime.step.player;

/**
 * Read access to the position {@code ServerGamePacketListenerImpl.tick} restores right after {@code doTick}: each extra
 * living step of a player starts from there. Implemented through {@code ServerGamePacketListenerImplAccessor}.
 */
public interface FirstGoodPosition {
    double localtime$firstGoodX();

    double localtime$firstGoodY();

    double localtime$firstGoodZ();
}
