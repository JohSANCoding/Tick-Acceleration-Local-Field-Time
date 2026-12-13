package localtime.client.entity;

import java.util.List;
import java.util.function.Consumer;
import localtime.client.ClientFields;
import localtime.clock.ClientRate;
import localtime.field.Field;
import localtime.field.FieldOverlap;
import localtime.mixin.client.AbstractArrowAccessor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.VehicleEntity;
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
 *
 * <p><b>Relative to the client's clock (unit W3b, rule C2).</b> The client ticks once per local step of the local
 * player ({@link ClientRate}). A root is governed when its rate (the covering field's, 4 outside every field) differs
 * from the client's rate, and its clock runs relative to the client's rate; a root at the client's rate takes one step
 * per client tick and is left to vanilla. With the client at 4 this is exactly W6a. A change of the client's rate
 * keeps every clock and converts its phase to the new base ({@link EntityClock#advance(int, int)}).
 *
 * <p>{@link #callRate}: the per-entity interpolation rule of W3b rule C3, registered in
 * {@code ClientRate.setCallRateRule} by {@code ClientPresentation}.
 *
 * <p>A firework rocket attached to an entity (an elytra boost) is not governed: it is ticked and drawn as vanilla, so
 * it runs on the local player's clock together with the player it boosts.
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
        // A change of the client's rate keeps every clock: each converts its phase to the new base (EntityClock.advance).
        int clientRate = ClientRate.quarters();
        CLOCKS.beginTick();
        return entity -> tickEntity(level, fields, clientRate, vanilla, entity);
    }

    /**
     * Rule C3 (unit W3b), registered in {@link ClientRate#setCallRateRule}: the rate in quarters at which
     * {@code entity}'s tick is actually called on the client ({@link ClientRate#lerpCallRate}). The rate of its root,
     * as {@link #wrapEntityLoop} decides it (a passenger is ticked once per call of its root), against the client's
     * rate; the client's rate when nothing is governed (no field known, level not running normally, an entity of
     * another level) or the root is never governed (carries a player, attached rocket).
     */
    public static int callRate(Object object) {
        int clientRate = ClientRate.quarters();
        if (!(object instanceof Entity entity) || !(entity.level() instanceof ClientLevel level)) {
            return clientRate;
        }
        List<Field> fields = ClientFields.locatedFields();
        if (fields.isEmpty() || !level.tickRateManager().runsNormally()) {
            return clientRate;
        }
        return ClientRate.lerpCallRate(rootRate(entity.getRootVehicle(), fields, clientRate), clientRate);
    }

    /**
     * The rate a root is stepped at: {@code clientRate} for a root that is never governed (carries a player, attached
     * rocket), otherwise the covering field's rate, 4 outside every field.
     */
    private static int rootRate(Entity root, List<Field> fields, int clientRate) {
        if (carriesPlayer(root) || attachedRocket(root)) {
            return clientRate; // never governed
        }
        Field field = FieldOverlap.nearestCovering(fields, root.getX(), root.getY(), root.getZ());
        return field == null ? ClientRate.NORMAL : field.rateQuarters();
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

    private static void tickEntity(ClientLevel level, List<Field> fields, int clientRate, Consumer<Entity> vanilla,
            Entity entity) {
        if (entity.isRemoved() || entity.isPassenger()) {
            vanilla.accept(entity);
            return;
        }
        int entityRate = rootRate(entity, fields, clientRate);
        if (entityRate == clientRate) {
            // One step per client tick: pure vanilla. Inside the local player's own field, or outside every field
            // while the local player is outside too.
            CLOCKS.release(entity);
            vanilla.accept(entity);
            return;
        }
        EntityClock clock = CLOCKS.govern(entity);
        int calls = EntityClock.calls(clock.advance(entityRate, clientRate), mover(entity), entity.isVehicle());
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
     * interpolates across the whole combined movement. Stops early when the entity has been removed or has become a
     * passenger (vanilla would skip the remaining calls anyway).
     */
    private static void tickRepeatedly(Entity entity, Consumer<Entity> vanilla, int calls) {
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        float yRot = entity.getYRot();
        float xRot = entity.getXRot();
        for (int i = 0; i < calls; i++) {
            if (i > 0 && (entity.isRemoved() || entity.isPassenger())) {
                break;
            }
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

    /**
     * A firework rocket attached to an entity (an elytra boost): never governed. Its attachment ({@code
     * isAttachedToEntity}) is private; the public {@code shouldRender(x, y, z)} at the rocket's own position is
     * {@code !isAttachedToEntity()} in 1.21.1, because the rocket's {@code shouldRenderAtSqrDistance(0)} is
     * {@code 0 < 4096 && !isAttachedToEntity()} and its {@code shouldRender} adds {@code && !isAttachedToEntity()}.
     */
    private static boolean attachedRocket(Entity root) {
        return root instanceof FireworkRocketEntity rocket
                && !rocket.shouldRender(rocket.getX(), rocket.getY(), rocket.getZ());
    }

    /** The kind of root for {@link EntityClock#calls}. */
    private static EntityClock.Mover mover(Entity root) {
        if (root instanceof Projectile) {
            return EntityClock.Mover.PROJECTILE;
        } else if (root instanceof ItemEntity) {
            return EntityClock.Mover.ITEM;
        } else if (root instanceof ExperienceOrb) {
            return EntityClock.Mover.EXPERIENCE_ORB;
        } else if (root instanceof FallingBlockEntity) {
            return EntityClock.Mover.FALLING_BLOCK;
        } else if (root instanceof PrimedTnt) {
            return EntityClock.Mover.PRIMED_TNT;
        } else if (root instanceof LivingEntity) {
            return EntityClock.Mover.LIVING;
        } else if (root instanceof VehicleEntity) {
            return EntityClock.Mover.VEHICLE;
        }
        return EntityClock.Mover.OTHER;
    }
}
