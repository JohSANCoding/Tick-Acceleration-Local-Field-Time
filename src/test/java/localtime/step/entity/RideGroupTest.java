package localtime.step.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit W3c, rule R1: which groups are player groups. */
class RideGroupTest {
    /** A rider tree node. */
    private static final class Node {
        final boolean player;
        Node vehicle;
        final List<Node> passengers = new ArrayList<>();

        Node(boolean player) {
            this.player = player;
        }

        Node carry(Node passenger) {
            passenger.vehicle = this;
            passengers.add(passenger);
            return this;
        }
    }

    private static final RideGroup.Shape<Node> SHAPE = new RideGroup.Shape<>() {
        @Override
        public Node vehicle(Node e) {
            return e.vehicle;
        }

        @Override
        public List<Node> passengers(Node e) {
            return e.passengers;
        }

        @Override
        public boolean isPlayer(Node e) {
            return e.player;
        }
    };

    private static Node player() {
        return new Node(true);
    }

    private static Node mob() {
        return new Node(false);
    }

    @Test
    void unmountedPlayerCarryingNothingIsAPlayerGroup() {
        Node p = player();
        assertTrue(RideGroup.soloPlayer(p, SHAPE));
        assertSame(p, RideGroup.root(p, SHAPE));
    }

    @Test
    void playerOnAMountIsAPlayerGroup() {
        Node p = player();
        Node horse = mob().carry(p);
        assertTrue(RideGroup.soloPlayer(p, SHAPE));
        assertSame(p, RideGroup.soloPlayerOf(horse, SHAPE));
        assertSame(horse, RideGroup.root(p, SHAPE));
    }

    @Test
    void playerWithOtherNonPlayerMembersAtAnyDepthIsAPlayerGroup() {
        Node p = player();
        Node pig = mob();
        Node boat = mob().carry(pig).carry(p);
        assertTrue(RideGroup.soloPlayer(p, SHAPE), "boat with the player and a pig");
        assertSame(p, RideGroup.soloPlayerOf(boat, SHAPE));

        Node deep = player();
        Node middle = mob().carry(deep);
        Node bottom = mob().carry(middle);
        assertTrue(RideGroup.soloPlayer(deep, SHAPE), "player at depth two");
        assertSame(deep, RideGroup.soloPlayerOf(bottom, SHAPE));
    }

    @Test
    void twoPlayersInOneGroupAreOrdinary() {
        Node a = player();
        Node b = player();
        Node boat = mob().carry(a).carry(b);
        assertFalse(RideGroup.soloPlayer(a, SHAPE));
        assertFalse(RideGroup.soloPlayer(b, SHAPE));
        assertNull(RideGroup.soloPlayerOf(boat, SHAPE));

        Node c = player();
        Node d = player();
        Node inner = mob().carry(d);
        Node outer = mob().carry(c).carry(inner);
        assertFalse(RideGroup.soloPlayer(c, SHAPE), "the second player is deeper");
        assertFalse(RideGroup.soloPlayer(d, SHAPE));
        assertNull(RideGroup.soloPlayerOf(outer, SHAPE));
    }

    @Test
    void aPlayerCarryingSomethingIsOrdinary() {
        Node p = player();
        Node parrot = mob();
        p.carry(parrot);
        assertFalse(RideGroup.soloPlayer(p, SHAPE), "unmounted, carrying a passenger");

        Node q = player();
        Node horse = mob().carry(q);
        q.carry(mob());
        assertFalse(RideGroup.soloPlayer(q, SHAPE), "riding and carrying");
        assertNull(RideGroup.soloPlayerOf(horse, SHAPE));
    }

    @Test
    void aPlayerCarryingAPlayerIsOrdinaryForBoth() {
        Node bottom = player();
        Node top = player();
        bottom.carry(top);
        assertFalse(RideGroup.soloPlayer(bottom, SHAPE));
        assertFalse(RideGroup.soloPlayer(top, SHAPE));
        assertNull(RideGroup.soloPlayerOf(bottom, SHAPE));
    }

    @Test
    void groupWithoutAPlayerHasNone() {
        Node bottom = mob().carry(mob());
        assertNull(RideGroup.soloPlayerOf(bottom, SHAPE));
    }
}
