package localtime.step.entity;

import java.util.List;
import localtime.step.player.PlayerStepper;

/**
 * Unit W3c, rule R1, as a pure function over any tree of riders: a group (a root vehicle with all its direct and
 * indirect passengers) is a <em>player group</em> when it contains exactly one player and that player carries no
 * passengers. An unmounted player who carries nothing is the one-member case. A group with two or more players is not
 * a player group (it stays ordinary for everyone in it).
 *
 * <p>No Minecraft types, so this is testable on a plain JVM; {@link EntityRideGroups} applies it to entities on both
 * sides (server: {@link PlayerStepper}, {@link EntityStepper}; client: {@code LocalPlayerClock}). Allocates nothing.
 */
public final class RideGroup {
    /** Marks "more than one player" during a walk. */
    private static final Object MANY = new Object();

    private RideGroup() {
    }

    /** How a tree of riders is read. Riding is acyclic (vanilla refuses a mount that would make a cycle). */
    public interface Shape<E> {
        /** The vehicle {@code e} rides, or {@code null}. */
        E vehicle(E e);

        /** The direct passengers of {@code e} (never {@code null}). */
        List<? extends E> passengers(E e);

        /** Whether {@code e} is a player. */
        boolean isPlayer(E e);
    }

    /** The root vehicle of {@code e}'s group ({@code e} itself if it rides nothing). */
    public static <E> E root(E e, Shape<E> shape) {
        E root = e;
        for (E v = shape.vehicle(root); v != null; v = shape.vehicle(root)) {
            root = v;
        }
        return root;
    }

    /**
     * Whether {@code player} belongs to a player group: it carries no passengers and is the only player in its group.
     */
    public static <E> boolean soloPlayer(E player, Shape<E> shape) {
        if (!shape.passengers(player).isEmpty()) {
            return false;
        }
        E root = root(player, shape);
        return root == player || onlyPlayer(root, shape) == player;
    }

    /**
     * The only player of the group whose root is {@code root}, if the group is a player group (exactly one player,
     * carrying nothing); otherwise {@code null} (no player, two or more, or the player carries passengers).
     */
    public static <E> E soloPlayerOf(E root, Shape<E> shape) {
        E p = onlyPlayer(root, shape);
        return p != null && shape.passengers(p).isEmpty() ? p : null;
    }

    /** The only player in the tree under {@code root} (root included), or {@code null} for none or several. */
    private static <E> E onlyPlayer(E root, Shape<E> shape) {
        Object found = walk(root, shape, null);
        @SuppressWarnings("unchecked")
        E player = found == MANY ? null : (E) found;
        return player;
    }

    /** Depth-first walk: {@code found} so far (null, a player, or {@link #MANY}); stops at the second player. */
    private static <E> Object walk(E e, Shape<E> shape, Object found) {
        if (shape.isPlayer(e)) {
            if (found != null) {
                return MANY;
            }
            found = e;
        }
        List<? extends E> passengers = shape.passengers(e);
        for (int i = 0, n = passengers.size(); i < n && found != MANY; i++) {
            found = walk(passengers.get(i), shape, found);
        }
        return found;
    }
}
