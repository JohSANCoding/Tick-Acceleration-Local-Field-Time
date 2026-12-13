package localfieldtime.time;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Own time of trial spawners and vaults: game time plus a saved offset, grown by one before each ticker call after the
 * first in a tick and shrunk by one on a tick a slow field withholds the call, so own time advances one per call. Their
 * stored deadlines are in own time, so nothing is converted when a field ends or on save. Reads with the block entity
 * at hand use {@link #of}; reads below an entry point use the context set by {@link #enter}. Server thread only.
 */
public final class BlockOwnTime {
    /** The NBT key of the offset, the one entities use too ({@link OwnTime#NBT_KEY}); written only when not 0. */
    public static final String TAG = OwnTime.NBT_KEY;

    /** The offset of the trial spawner or vault whose entry point is running now; 0 when none is. */
    private static long contextOffset;

    private BlockOwnTime() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Reads

    /** The offset of {@code owner} if it keeps own time ({@link OwnClock}), otherwise 0. */
    public static long offsetOf(Object owner) {
        return owner instanceof OwnClock clock ? clock.localfieldtime$timeOffset() : 0L;
    }

    /** {@code gameTime} in the own time of {@code owner} (a block entity or a {@code TrialSpawner}). */
    public static long of(Object owner, long gameTime) {
        return gameTime + offsetOf(owner);
    }

    /** {@code gameTime} in the own time of the current context; unchanged when no context is set. */
    public static long contextual(long gameTime) {
        return gameTime + contextOffset;
    }

    /**
     * Enters the context of {@code owner} at an outermost entry point (the trial spawner's state update, the vault's
     * ticker, {@code tryInsertKey}); returns the previous context for {@link #exit}.
     */
    public static long enter(Object owner) {
        long previous = contextOffset;
        contextOffset = offsetOf(owner);
        return previous;
    }

    /** Restores the context saved by {@link #enter}. */
    public static void exit(long previous) {
        contextOffset = previous;
    }

    /** Own time of {@code blockEntity} now ({@code level.getGameTime() + offset}). For tests and diagnostics. */
    public static long ownTime(BlockEntity blockEntity) {
        Level level = blockEntity.getLevel();
        return (level == null ? 0L : level.getGameTime()) + offsetOf(blockEntity);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Bookkeeping, from BlockEntityStepper

    /** Vanilla's own ticker call of {@code blockEntity} goes ahead this tick. */
    public static void vanillaCall(BlockEntity blockEntity, long gameTime) {
        if (blockEntity instanceof OwnClock.Holder holder) {
            holder.localfieldtime$setLastCallTime(gameTime);
        }
    }

    /**
     * An extra step of {@code blockEntity} is about to call its ticker: one more call in this tick. A changed offset
     * marks the chunk unsaved, so a save never keeps an offset that does not match the stored deadlines.
     */
    public static void extraCall(BlockEntity blockEntity, Level level) {
        if (blockEntity instanceof OwnClock.Holder holder) {
            long now = level.getGameTime();
            if (holder.localfieldtime$lastCallTime() == now) {
                holder.localfieldtime$setTimeOffset(holder.localfieldtime$timeOffset() + 1L);
                level.blockEntityChanged(blockEntity.getBlockPos());
            } else {
                holder.localfieldtime$setLastCallTime(now); // its first call this tick (a late ticker): no step to add
            }
        }
    }

    /** A slow field withholds vanilla's call of {@code blockEntity} this tick. */
    public static void withheld(BlockEntity blockEntity, Level level) {
        if (blockEntity instanceof OwnClock.Holder holder) {
            holder.localfieldtime$setTimeOffset(holder.localfieldtime$timeOffset() - 1L);
            level.blockEntityChanged(blockEntity.getBlockPos());
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // NBT

    /** Writes the offset of {@code holder} to {@code output} when it is not 0. */
    public static void save(OwnClock.Holder holder, ValueOutput output) {
        long offset = holder.localfieldtime$timeOffset();
        if (offset != 0L) {
            output.putLong(TAG, offset);
        }
    }

    /** Reads the offset of {@code holder} from {@code input} (0 when no key is present; see {@link OwnTime#read}). */
    public static void load(OwnClock.Holder holder, ValueInput input) {
        holder.localfieldtime$setTimeOffset(OwnTime.read(input));
    }
}
