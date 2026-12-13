package localtime.step;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AllowanceWindowTest {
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
