package localtime.compat.irons;

import net.minecraft.world.level.Level;

/**
 * Unit W7a, rule I2: what {@link IronsBridge} needs of Iron's Spells' {@code MagicManager}: its per-level magic pass,
 * {@code MagicManager.tick(Level)}. The compat mixin {@code localtime.mixin.compat.irons.MagicManagerMixin} adds this
 * interface to {@code MagicManager}; GameTests implement it with a stand-in.
 */
public interface MagicTicker {
    /** Runs the manager's {@code tick(level)}. */
    void localtime$tick(Level level);
}
