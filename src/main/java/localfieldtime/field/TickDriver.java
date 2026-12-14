package localfieldtime.field;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * The level-tick work {@link FieldManager} drives from its {@code LevelTickEvent.Pre} callback, implemented by
 * {@code localfieldtime.step} so this package does not depend on it. Called each level tick in a fixed order: overload
 * check, then after the snapshot {@link #beginLevel} and {@link #beginPlayers}, also with an empty index, which
 * disposes the level's stepping state. Server thread only.
 */
public interface TickDriver {
    /** Whether {@code level} has stepping state (its index was non-empty at its last tick). */
    boolean isActive(ServerLevel level);

    /**
     * Feeds the time {@code level}'s extra rounds took in its previous tick to its overload window; returns the
     * window's average in nanoseconds if that trips it against {@code budgetNanos}, otherwise -1.
     */
    long checkOverload(ServerLevel level, long budgetNanos);

    /** Starts {@code level}'s tick with {@code index}, the index just built: the level's steppers. */
    void beginLevel(ServerLevel level, FieldIndex index);

    /** Decides the steps of every player in {@code level} for this tick from {@code index}; after the level's start. */
    void beginPlayers(ServerLevel level, FieldIndex index);

    /** Ticks in the overload window. */
    int overloadWindow();

    /** Nanoseconds as milliseconds with one decimal, for the overload message and log. */
    String millisOneDecimal(long nanos);

    /** The chat message telling an owner its field was switched off by overload protection. */
    Component overloadMessage(String averageMs, String budgetMs);

    /** The chat message telling an owner overload protection slowed its field to {@code rate} (plain text). */
    Component overloadSlowedMessage(String averageMs, String budgetMs, String rate);
}
