package localfieldtime.client.entity;

import java.util.List;
import java.util.function.Consumer;
import localfieldtime.client.ClientFields;
import localfieldtime.field.Field;
import localfieldtime.field.FieldOverlap;
import localfieldtime.mixin.client.AbstractArrowAccessor;
import localfieldtime.time.ClientRate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Connects the client's entity clocks ({@link EntityClock}, {@link DrawRule}) to the game, from the client mixins. A
 * root is governed when its rate (the covering field's, 4 outside every field) differs from the client's; a root at
 * the client's rate is left to vanilla. Roots carrying a player and firework rockets attached to an entity (an elytra
 * boost) are never governed, so they run on the local player's clock. Client main thread only.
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

    /**
     * The consumer for the level's entity loop this client tick: vanilla's, with every clock cleared, when no field is
     * known or the game is frozen; otherwise one that governs each root.
     */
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
        // A change of the client's rate keeps every clock; each converts its phase in EntityClock.advance.
        int clientRate = ClientRate.quarters();
        CLOCKS.beginTick();
        return entity -> tickEntity(level, fields, clientRate, vanilla, entity);
    }

    /**
     * The rate in quarters at which {@code entity}'s tick is really called on the client, for interpolation lengths
     * ({@link ClientRate#lerpCallRate}): its root's rate as {@link #wrapEntityLoop} decides it, since a passenger is
     * ticked once per call of its root; the client's rate when nothing is governed.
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

    /** The rate a root steps at: {@code clientRate} if it is never governed, else the covering field's, or 4. */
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

    /**
     * Moves the extracted position of a root in lead mode along its velocity by the clock's shift. The renderer draws
     * at the state's position minus the camera, so the clock's camera offset at 0 is minus that shift.
     */
    public static void shiftDrawnPosition(EntityRenderState state, EntityClock clock, float pt) {
        state.x -= clock.cameraX(0.0, pt);
        state.y -= clock.cameraY(0.0, pt);
        state.z -= clock.cameraZ(0.0, pt);
    }

    private static void tickEntity(ClientLevel level, List<Field> fields, int clientRate, Consumer<Entity> vanilla,
            Entity entity) {
        if (entity.isRemoved() || entity.isPassenger()) {
            vanilla.accept(entity);
            return;
        }
        int entityRate = rootRate(entity, fields, clientRate);
        if (entityRate == clientRate) {
            // One step per client tick: pure vanilla.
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
                entity instanceof AbstractArrow arrow && ((AbstractArrowAccessor) arrow).localfieldtime$inGround(),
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
     * Runs vanilla's per-entity tick {@code calls} times, then restores the old position and rotation from before the
     * first call, so a frame interpolates across the whole movement. Stops early if the entity is removed or mounted.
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
     * A firework rocket attached to an entity (an elytra boost). {@code isAttachedToEntity} is private;
     * {@code shouldRender} at the rocket's own position equals {@code !isAttachedToEntity()}.
     */
    private static boolean attachedRocket(Entity root) {
        return root instanceof FireworkRocketEntity rocket
                && !rocket.shouldRender(rocket.getX(), rocket.getY(), rocket.getZ());
    }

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
