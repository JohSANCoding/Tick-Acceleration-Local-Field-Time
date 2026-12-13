package localfieldtime.time;

/**
 * A block entity (or an object owned by one) that keeps its own time, {@code level.getGameTime()} plus a persistent
 * offset ({@link BlockOwnTime}). Implemented by mixins on {@code TrialSpawnerBlockEntity} and
 * {@code VaultBlockEntity} (the offset itself, saved with the block), and on {@code TrialSpawner} (which answers its
 * owning block entity's offset).
 */
public interface OwnClock {
    /** The offset of own time from the level's game time; 0 for a block entity that has never been in a field. */
    long localfieldtime$timeOffset();

    /** A block entity that holds the offset itself (not one that only answers another's). */
    interface Holder extends OwnClock {
        void localfieldtime$setTimeOffset(long offset);

        /** The game time of the last ticker call this block entity took ({@link BlockOwnTime}); not saved. */
        long localfieldtime$lastCallTime();

        void localfieldtime$setLastCallTime(long gameTime);
    }
}
