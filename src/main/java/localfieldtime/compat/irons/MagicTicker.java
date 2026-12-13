package localfieldtime.compat.irons;

import net.minecraft.world.level.Level;

/**
 * What {@link IronsBridge} needs of Iron's Spells' {@code MagicManager}: its per-level pass {@code tick(Level)}. Added
 * to {@code MagicManager} by {@code localfieldtime.mixin.compat.irons.MagicManagerMixin}; GameTests use a stand-in.
 */
public interface MagicTicker {
    /** Runs the manager's {@code tick(level)}. */
    void localfieldtime$tick(Level level);
}
