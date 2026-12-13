package localfieldtime.time;

import localfieldtime.step.entity.EntityStepper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * A living entity's own time, {@code level.getGameTime() + offset}, implemented through
 * {@code LivingEntityOwnTimeMixin}. Only {@link EntityStepper} changes the offset: +1 before each step after the first
 * in a server tick, -1 on a tick a slow field holds the entity, so own time advances one per step and stays continuous
 * after the field. Players keep offset 0. Saved under {@link #NBT_KEY} only when not 0.
 */
public interface OwnTime {
    /** The NBT key of the offset, written only when the offset is not 0. */
    String NBT_KEY = "localfieldtime:time_offset";

    /** The key written by builds from before the mod was renamed (mod id {@code localtime}): read, never written. */
    String LEGACY_NBT_KEY = "localtime:time_offset";

    long localfieldtime$timeOffset();

    void localfieldtime$setTimeOffset(long offset);

    /** The offset saved in {@code tag}: under {@link #NBT_KEY}, else under {@link #LEGACY_NBT_KEY}, else 0. */
    static long read(CompoundTag tag) {
        if (tag.contains(NBT_KEY, Tag.TAG_LONG)) {
            return tag.getLong(NBT_KEY);
        }
        return tag.contains(LEGACY_NBT_KEY, Tag.TAG_LONG) ? tag.getLong(LEGACY_NBT_KEY) : 0L;
    }

    /** {@code gameTime} as seen by {@code entity}, a {@code LivingEntity}: {@code gameTime + offset}. */
    static long of(LivingEntity entity, long gameTime) {
        return gameTime + ((OwnTime) entity).localfieldtime$timeOffset();
    }

    /** The offset of {@code entity}, a {@code LivingEntity}. For tests and diagnostics. */
    static long offsetOf(LivingEntity entity) {
        return ((OwnTime) entity).localfieldtime$timeOffset();
    }

    /** Whether an offset is kept for {@code entity}: a non-player living entity. */
    static boolean counts(Object entity) {
        return entity instanceof LivingEntity && !(entity instanceof Player);
    }

    /** Adds {@code delta} to the offset of {@code entity} if it {@linkplain #counts counts}. */
    static void shift(Object entity, long delta) {
        if (counts(entity)) {
            OwnTime t = (OwnTime) entity;
            t.localfieldtime$setTimeOffset(t.localfieldtime$timeOffset() + delta);
        }
    }
}
