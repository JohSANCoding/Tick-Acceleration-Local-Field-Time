package localtime.step;

import localtime.step.block.BlockEntityStepper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Unit W4e: trial spawners and vaults follow the field through their own time (rules T1 to T3).
 *
 * <p><b>Own time (T1).</b> A {@code TrialSpawnerBlockEntity} or {@code VaultBlockEntity} ({@link OwnClock.Holder})
 * has an offset, 0 by default, kept for the life of the block entity and saved in its NBT under {@link #TAG} only when
 * it is not 0. Its own time is {@code level.getGameTime() + offset}. Every timestamp the block stores (spawn delays,
 * cooldown, vault pauses) is written and compared in own time, so nothing is converted when a field ends or the world
 * is saved. The offset is not part of either block entity's update tag (both build that tag from other data), so it is
 * never sent to clients.
 *
 * <p><b>Bookkeeping (T2).</b> {@link BlockEntityStepper} calls {@link #vanillaCall} when vanilla's own ticker call of
 * such a block entity goes ahead, {@link #extraCall} before each extra step, and {@link #withheld} when a slow field
 * withholds vanilla's call. In a tick in which the block entity takes {@code n} ticker calls the offset grows by
 * {@code n - 1} (before every call after the first); in a tick a field gives it no call it shrinks by one. So own time
 * advances by exactly one per ticker call at every rate and is continuous when the field ends. A changed offset marks
 * the block entity's chunk unsaved ({@code Level.blockEntityChanged}, no neighbour or comparator update) so a save
 * never keeps an offset that does not match the stored timestamps.
 *
 * <p><b>Reads (T3).</b> Every server-side {@code getGameTime()} read in the trial spawner and vault code is adapted by
 * a mixin. Where the method has the owning block entity (or the {@code TrialSpawner}, which knows it) the read adds
 * that block entity's offset directly ({@link #of}). Where it has neither (methods of the data classes, and static
 * vault methods below an entry point) it adds the offset of the current context ({@link #contextual}), which the
 * outermost trial spawner or vault entry point sets on entry from its block entity and restores on exit
 * ({@link #enter}, {@link #exit}): the trial spawner's state update inside {@code TrialSpawner.tickServer}, the vault's
 * server ticker, and {@code VaultBlockEntity.Server.tryInsertKey} (a player inserting a key, outside the ticker). A read
 * with no context set sees the game time unchanged. Cost without fields: one static field read and an add per
 * contextual read; an {@code instanceof}, an interface call and a field read or two per direct read.
 *
 * <p>Server thread only.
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
        return owner instanceof OwnClock clock ? clock.localtime$timeOffset() : 0L;
    }

    /** {@code gameTime} in the own time of {@code owner} (a block entity or a {@code TrialSpawner}). */
    public static long of(Object owner, long gameTime) {
        return gameTime + offsetOf(owner);
    }

    /** {@code gameTime} in the own time of the current context; unchanged when no context is set. */
    public static long contextual(long gameTime) {
        return gameTime + contextOffset;
    }

    /** Enters the context of {@code owner}; returns the previous context for {@link #exit}. */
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
            holder.localtime$setLastCallTime(gameTime);
        }
    }

    /** An extra step of {@code blockEntity} is about to call its ticker: one more call in this tick. */
    public static void extraCall(BlockEntity blockEntity, Level level) {
        if (blockEntity instanceof OwnClock.Holder holder) {
            long now = level.getGameTime();
            if (holder.localtime$lastCallTime() == now) {
                holder.localtime$setTimeOffset(holder.localtime$timeOffset() + 1L);
                level.blockEntityChanged(blockEntity.getBlockPos());
            } else {
                holder.localtime$setLastCallTime(now); // its first call this tick (a late ticker): no step to add
            }
        }
    }

    /** A slow field withholds vanilla's call of {@code blockEntity} this tick. */
    public static void withheld(BlockEntity blockEntity, Level level) {
        if (blockEntity instanceof OwnClock.Holder holder) {
            holder.localtime$setTimeOffset(holder.localtime$timeOffset() - 1L);
            level.blockEntityChanged(blockEntity.getBlockPos());
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // NBT

    /** Writes the offset of {@code holder} to {@code tag} when it is not 0. */
    public static void save(OwnClock.Holder holder, CompoundTag tag) {
        long offset = holder.localtime$timeOffset();
        if (offset != 0L) {
            tag.putLong(TAG, offset);
        }
    }

    /** Reads the offset of {@code holder} from {@code tag} (0 when the key is absent). */
    public static void load(OwnClock.Holder holder, CompoundTag tag) {
        holder.localtime$setTimeOffset(tag.getLong(TAG));
    }
}
