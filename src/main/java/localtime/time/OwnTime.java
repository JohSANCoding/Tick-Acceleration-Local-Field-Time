package localtime.time;

import localtime.step.entity.EntityStepper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Unit W4d, rules E1 and E3: implemented by every {@code LivingEntity} through
 * {@code localtime.mixin.entity.LivingEntityOwnTimeMixin}. A living entity's <em>own time</em> is
 * {@code level.getGameTime() + offset}; the offset is 0 by default, so an entity that has never been inside a field reads
 * exactly the game time. The offset changes only through {@link EntityStepper} (rule E2): {@code +1} before each step
 * after the first in a server tick, {@code -1} in a tick in which a slow field holds the entity (no step at all). So its
 * own time advances by exactly one per step, at every rate, and stays continuous when it leaves the field (the offset is
 * kept). Players are never adjusted (their offset stays 0).
 *
 * <p>Saved in the entity's NBT under {@link #NBT_KEY} only when it is not 0.
 *
 * <p>Method names carry the {@code localtime$} prefix so they cannot collide with vanilla or other mods.
 */
public interface OwnTime {
    /** The NBT key of the offset, written only when the offset is not 0. */
    String NBT_KEY = "localtime:time_offset";

    long localtime$timeOffset();

    void localtime$setTimeOffset(long offset);

    /** {@code gameTime} as seen by {@code entity}, a {@code LivingEntity}: {@code gameTime + offset}. */
    static long of(LivingEntity entity, long gameTime) {
        return gameTime + ((OwnTime) entity).localtime$timeOffset();
    }

    /** The offset of {@code entity}, a {@code LivingEntity}. For tests and diagnostics. */
    static long offsetOf(LivingEntity entity) {
        return ((OwnTime) entity).localtime$timeOffset();
    }

    /** Whether rule E2 keeps an offset for {@code entity}: a non-player living entity. */
    static boolean counts(Object entity) {
        return entity instanceof LivingEntity && !(entity instanceof Player);
    }

    /** Rule E2: adds {@code delta} to the offset of {@code entity} if it {@linkplain #counts counts}. */
    static void shift(Object entity, long delta) {
        if (counts(entity)) {
            OwnTime t = (OwnTime) entity;
            t.localtime$setTimeOffset(t.localtime$timeOffset() + delta);
        }
    }
}
