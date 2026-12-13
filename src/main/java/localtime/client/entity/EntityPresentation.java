package localtime.client.entity;

import java.util.List;
import java.util.function.Consumer;
import localtime.client.ClientFields;
import localtime.field.Field;
import localtime.field.FieldOverlap;
import localtime.mixin.client.AbstractArrowAccessor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Client presentation of entities inside a field (unit W6a): owns the client's entity clocks and connects them to the
 * game. The decisions are in {@link EntityClock} and {@link DrawRule}; this class only reads the game and calls them.
 * Client only, client main thread only; reached from the client mixins ({@code localtime.mixin.client}) and from
 * {@code ClientPresentation}, never from common code.
 *
 * <ul>
 *   <li>{@link #wrapEntityLoop}: once per client tick, from {@code ClientLevel.tickEntities}. Returns vanilla's
 *       consumer unchanged when the client knows no field (clearing all clocks) or the game is frozen; otherwise a
 *       consumer that governs each root (rules C1 to C3).</li>
 *   <li>{@link #drawingClock}: per drawn entity and frame, from {@code LevelRenderer.renderLevel} (rule C4).</li>
 *   <li>{@link #reset}: logout and respawn or dimension change (rule C5).</li>
 * </ul>
 */
public final class EntityPresentation {
    private static final EntityClockTable<Entity> CLOCKS = new EntityClockTable<>();
    /** The level whose entities the clocks belong to; a different level clears them. */
    private static ClientLevel clockLevel;

    private EntityPresentation() {
    }

    /** Forgets every clock (logout, respawn or dimension change). */
    public static void reset() {
        CLOCKS.clear();
        clockLevel = null;
    }

    /** The consumer to pass to the level's entity loop this client tick, wrapping {@code vanilla} when needed. */
    public static Consumer<Entity> wrapEntityLoop(ClientLevel level, Consumer<Entity> vanilla) {
        List<Field> fields = ClientFields.locatedFields();
        if (fields.isEmpty() || !level.tickRateManager().runsNormally()) {
            CLOCKS.clear();
            return vanilla;
        }
        if (level != clockLevel) {
            CLOCKS.clear();
            clockLevel = level;
        }
        CLOCKS.beginTick();
        return entity -> tickEntity(level, fields, vanilla, entity);
    }

    /**
     * The clock that decides how {@code entity} is drawn this frame (its root's clock for a passenger), or
     * {@code null} to draw it as vanilla.
     */
    public static EntityClock drawingClock(Entity entity) {
        if (CLOCKS.isEmpty()) {
            return null;
        }
        EntityClock clock = CLOCKS.get(entity.isPassenger() ? entity.getRootVehicle() : entity);
        return clock != null && clock.altersDrawing() ? clock : null;
    }

    private static void tickEntity(ClientLevel level, List<Field> fields, Consumer<Entity> vanilla, Entity entity) {
        if (entity.isRemoved() || entity.isPassenger()) {
            vanilla.accept(entity);
            return;
        }
        Field field = carriesPlayer(entity) ? null
                : FieldOverlap.nearestCovering(fields, entity.getX(), entity.getY(), entity.getZ());
        if (field == null) {
            CLOCKS.release(entity);
            vanilla.accept(entity);
            return;
        }
        EntityClock clock = CLOCKS.govern(entity);
        int calls = EntityClock.calls(clock.advance(field.rateQuarters()), entity instanceof LivingEntity);
        if (calls == 1) {
            vanilla.accept(entity);
        } else if (calls > 1) {
            tickRepeatedly(entity, vanilla, calls);
        }
        Vec3 v = entity.getDeltaMovement();
        clock.classify(entity instanceof Projectile,
                entity instanceof AbstractArrow arrow && ((AbstractArrowAccessor) arrow).localtime$inGround(),
                v.x, v.y, v.z);
        if (clock.needsClip()) {
            Vec3 from = entity.position();
            BlockHitResult hit = level.clip(new ClipContext(from, from.add(v), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, entity));
            if (hit.getType() != HitResult.Type.MISS) {
                Vec3 at = hit.getLocation();
                clock.limitLead(from.x, from.y, from.z, at.x, at.y, at.z);
            }
        }
    }

    /**
     * Runs vanilla's per-entity tick {@code calls} times, then sets the old position and rotation to the entity's
     * position and rotation before the first call (what the first call's {@code setOldPosAndRot} wrote), so a frame
     * interpolates across the whole combined movement.
     */
    private static void tickRepeatedly(Entity entity, Consumer<Entity> vanilla, int calls) {
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        float yRot = entity.getYRot();
        float xRot = entity.getXRot();
        for (int i = 0; i < calls; i++) {
            vanilla.accept(entity);
        }
        entity.xo = x;
        entity.yo = y;
        entity.zo = z;
        entity.xOld = x;
        entity.yOld = y;
        entity.zOld = z;
        entity.yRotO = yRot;
        entity.xRotO = xRot;
    }

    /** A player, or anything with a player among its passengers at any depth: never governed. */
    private static boolean carriesPlayer(Entity root) {
        return root instanceof Player || (root.isVehicle() && root.countPlayerPassengers() > 0);
    }
}
