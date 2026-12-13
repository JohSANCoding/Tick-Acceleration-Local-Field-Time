package localfieldtime.step.entity;

import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * The {@link RideGroup} rule applied to entities. Common code, so the server steppers and the client's
 * {@code LocalPlayerClock} read the same rule.
 */
public final class EntityRideGroups {
    private static final RideGroup.Shape<Entity> SHAPE = new RideGroup.Shape<>() {
        @Override
        public Entity vehicle(Entity e) {
            return e.getVehicle();
        }

        @Override
        public List<Entity> passengers(Entity e) {
            return e.getPassengers();
        }

        @Override
        public boolean isPlayer(Entity e) {
            return e instanceof Player;
        }
    };

    private EntityRideGroups() {
    }

    /**
     * Whether {@code player} is in a player group: it carries no passengers and is the only player in its group
     * (unmounted, or riding a group with no other player).
     */
    public static boolean soloPlayer(Player player) {
        return RideGroup.soloPlayer(player, SHAPE);
    }

    /** The only player of the group with root vehicle {@code root} if the group is a player group, else null. */
    public static Entity soloPlayerOf(Entity root) {
        return RideGroup.soloPlayerOf(root, SHAPE);
    }
}
