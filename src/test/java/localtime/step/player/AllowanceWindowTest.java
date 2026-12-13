package localtime.step.player;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AllowanceWindowTest {
    /** Unit W3c, rule R8: the vehicle's squared-distance limit grows with the square of the allowance. */
    @Test
    void vehicleLimitGrowsWithTheSquareOfTheAllowance() {
        assertEquals(100.0, AllowanceWindow.vehicleBudget(100.0, 1));
        assertEquals(100.0, AllowanceWindow.vehicleBudget(100.0, 0), "a 0-step tick: at least vanilla's");
        assertEquals(1600.0, AllowanceWindow.vehicleBudget(100.0, 4));
        assertEquals(6400.0, AllowanceWindow.vehicleBudget(100.0, 8));
        assertEquals(400.0, AllowanceWindow.vehicleBudget(25.0, 4), "applied to another mod's value");
    }

    @Test
    void largestOfThisTickAndTheTwoBefore() {
        AllowanceWindow w = new AllowanceWindow();
        assertEquals(1, w.max(100), "nothing recorded: ordinary");
        w.record(100, 8);
        assertEquals(8, w.max(100));
        w.record(101, 4);
        assertEquals(8, w.max(101));
        w.record(102, 0);
        assertEquals(8, w.max(102), "still within three ticks");
        assertEquals(4, w.max(103), "tick 100 has left the window");
        assertEquals(1, w.max(104), "only the 0-step tick is left: at least 1");
        assertEquals(1, w.max(110), "all old");
    }

    @Test
    void aRecordReplacesTheOneThreeTicksOlder() {
        AllowanceWindow w = new AllowanceWindow();
        w.record(7, 32);
        w.record(10, 2);
        assertEquals(2, w.max(10));
        assertEquals(2, w.max(12));
        assertEquals(1, w.max(13));
    }

    @Test
    void ticksBeforeTheRecordDoNotSeeIt() {
        AllowanceWindow w = new AllowanceWindow();
        w.record(50, 16);
        assertEquals(1, w.max(49));
        w.record(-1, 8);
        assertEquals(8, w.max(0), "negative ticks work too");
    }

    /** Rule V1. */
    @Test
    void packetCapScalesWithTheAllowance() {
        assertEquals(5, AllowanceWindow.packetCap(5, 1), "normal");
        assertEquals(5, AllowanceWindow.packetCap(5, 0), "a 0-step window still allows vanilla's 5");
        assertEquals(10, AllowanceWindow.packetCap(5, 2));
        assertEquals(20, AllowanceWindow.packetCap(5, 4), "4x");
        assertEquals(40, AllowanceWindow.packetCap(5, 8), "8x");
        assertEquals(Integer.MAX_VALUE, AllowanceWindow.packetCap(5, Integer.MAX_VALUE));
    }

    /** Rule V2. */
    @Test
    void miningSlackIsTheStepsBeyondTheFirst() {
        assertEquals(0, AllowanceWindow.miningSlack(0), "slow rate, waiting tick");
        assertEquals(0, AllowanceWindow.miningSlack(1), "normal or slow");
        assertEquals(1, AllowanceWindow.miningSlack(2), "2x");
        assertEquals(3, AllowanceWindow.miningSlack(4), "4x");
        assertEquals(7, AllowanceWindow.miningSlack(8), "8x");
    }

    /** Dirt with a stone shovel: 4 / 0.5 / 30 per step, accepted at STOP from 3 steps (0.8 >= 0.7). */
    private static final float DIRT_STONE_SHOVEL = 4.0F / 0.5F / 30.0F;

    /** Rule V2, round 2 (review point 4): one budget per player per server tick, shared by its STOP actions. */
    @Test
    void miningSlackIsOneBudgetPerServerTick() {
        AllowanceWindow w = new AllowanceWindow();
        // 4x: budget 3. Two adjacent dirt blocks, START and STOP in the same server tick (j = 0 for each).
        assertEquals(2, w.takeMiningSlack(100, 4, DIRT_STONE_SHOVEL, 0), "the first takes only what it needs");
        assertEquals(2, w.miningSlackUsed(100));
        assertEquals(0, w.takeMiningSlack(100, 4, DIRT_STONE_SHOVEL, 0), "1 left is not enough: takes nothing");
        assertEquals(2, w.miningSlackUsed(100), "nothing taken by the refused STOP");
        assertEquals(false, AllowanceWindow.accepted(DIRT_STONE_SHOVEL, 0, 0), "so the second is not accepted early");
        assertEquals(2, w.takeMiningSlack(101, 4, DIRT_STONE_SHOVEL, 0), "a new server tick has a new budget");
        assertEquals(0, w.miningSlackUsed(102));
    }

    @Test
    void aStopThatIsAcceptedAnywayTakesNothing() {
        AllowanceWindow w = new AllowanceWindow();
        assertEquals(0, w.takeMiningSlack(5, 8, DIRT_STONE_SHOVEL, 2), "j = 2: 0.8 already");
        assertEquals(0, w.takeMiningSlack(5, 8, 1.0F, 0), "an instant block");
        assertEquals(0, w.miningSlackUsed(5));
        assertEquals(0, w.takeMiningSlack(5, 1, DIRT_STONE_SHOVEL, 0), "normal rate: no budget");
        assertEquals(0, w.takeMiningSlack(5, 8, 0.01F, 0), "too slow to reach 0.7 within 7 steps: takes nothing");
        assertEquals(0, w.miningSlackUsed(5));
    }

    @Test
    void slackNeededMatchesVanillasFloatCheck() {
        assertEquals(2, AllowanceWindow.slackNeeded(DIRT_STONE_SHOVEL, 0, 3));
        assertEquals(1, AllowanceWindow.slackNeeded(DIRT_STONE_SHOVEL, 1, 3));
        assertEquals(0, AllowanceWindow.slackNeeded(DIRT_STONE_SHOVEL, 0, 1), "not reachable with 1");
        assertEquals(0, AllowanceWindow.slackNeeded(DIRT_STONE_SHOVEL, 0, 0));
        for (int k = 0; k < 40; k++) {
            float p = 0.7F / (k + 1);
            int need = AllowanceWindow.slackNeeded(p, 0, 63);
            assertEquals(true, p * (float) (need + 1) >= 0.7F || need == 0 && !(p * 64.0F >= 0.7F), "k " + k);
            if (need > 0) {
                assertEquals(false, p * (float) need >= 0.7F, "the fewest: " + k);
            }
        }
    }

    /**
     * Rule V1, round 2 (review point 6): vanilla refuses a packet when {@code d10 - d9 > budget * i}, {@code d10} the
     * squared distance from the tick's first position and {@code i} the packets this tick; the budget is now scaled
     * by S.
     */
    @Test
    void movementBudgetFollowsTheAllowance() {
        assertEquals(100.0F, AllowanceWindow.movementBudget(100.0F, 1), "S = 1: vanilla");
        assertEquals(100.0F, AllowanceWindow.movementBudget(100.0F, 0), "at least 1");
        assertEquals(300.0F, AllowanceWindow.movementBudget(300.0F, 1));
        assertEquals(800.0F, AllowanceWindow.movementBudget(100.0F, 8));
        assertEquals(2400.0F, AllowanceWindow.movementBudget(300.0F, 8), "gliding");
        // The review's example: 8x, eight steps down of 3.7 blocks each in one server tick, velocity^2 at most 16.
        int s = 8;
        int packets = 8;
        double d10 = Math.pow(8 * 3.7, 2); // 876.16
        double d9 = 16.0;
        assertEquals(true, refused(d10, d9, 100.0F, packets, 1), "vanilla: 8 > 5 packets collapse to 1, 860 > 100");
        assertEquals(true, refused(d10, d9, 100.0F, packets, s), "round 1 (cap only): 860 > 100 * 8");
        assertEquals(false, refused(d10, d9, AllowanceWindow.movementBudget(100.0F, s), packets, s),
                "round 2: 860 <= 800 * 8");
        // A bunched pair of ticks: 16 packets of 3.7 blocks arrive between two server ticks.
        double bunched = Math.pow(16 * 3.7, 2); // 3504.64
        assertEquals(true, refused(bunched, d9, 100.0F, 16, s), "round 1: 3488 > 100 * 16");
        assertEquals(false, refused(bunched, d9, AllowanceWindow.movementBudget(100.0F, s), 16, s),
                "round 2: 16 <= 40 packets, 3488 <= 800 * 16");
        // Still refused: a jump of 30 blocks in a single packet at 8x (900 > 800).
        assertEquals(true, refused(900.0, 0.0, AllowanceWindow.movementBudget(100.0F, s), 1, s));
    }

    /** Vanilla's "moved too quickly" test with the packet cap and budget of rule V1. */
    private static boolean refused(double d10, double d9, float budget, int packets, int allowance) {
        int i = packets;
        if (i > AllowanceWindow.packetCap(AllowanceWindow.VANILLA_PACKET_CAP, allowance)) {
            i = 1;
        }
        return d10 - d9 > (double) (budget * (float) i);
    }

    /**
     * Rule V2 with vanilla's STOP check {@code progress * (j + 1) >= 0.7}: a block broken by a stone shovel (dirt,
     * 0.2667 per step, 4 steps) with START and STOP in the same server tick is accepted at 4x and 8x, not at 1x.
     */
    @Test
    void quickBreakAcceptedAtStopOnlyWhenFast() {
        float perStep = 4.0F / 0.5F / 30.0F;
        int j = 0; // START and STOP between the same two server ticks
        assertEquals(false, perStep * (j + AllowanceWindow.miningSlack(1) + 1) >= 0.7F, "1x: deferred");
        assertEquals(true, perStep * (j + AllowanceWindow.miningSlack(4) + 1) >= 0.7F, "4x");
        assertEquals(true, perStep * (j + AllowanceWindow.miningSlack(8) + 1) >= 0.7F, "8x");
    }
}
