package localfieldtime.step.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import localfieldtime.field.Field;
import localfieldtime.step.FieldClocks;
import org.junit.jupiter.api.Test;

class RandomTickRuleTest {
    private static final UUID A = new UUID(0, 1);

    @Test
    void ordinaryDrawIsRejectedOnlyInsideAFieldEarningZeroSteps() {
        assertTrue(RandomTickRule.ordinaryRuns(RandomTickRule.NOT_COVERED), "outside every field: vanilla");
        assertFalse(RandomTickRule.ordinaryRuns(0));
        for (int steps = 1; steps <= 8; steps++) {
            assertTrue(RandomTickRule.ordinaryRuns(steps), "steps " + steps);
        }
    }

    @Test
    void extraDrawRunsOnlyInsideAFieldEarningTheRound() {
        for (int round = 2; round <= 8; round++) {
            assertFalse(RandomTickRule.extraRuns(RandomTickRule.NOT_COVERED, round), "outside, round " + round);
            for (int steps = 0; steps <= 8; steps++) {
                assertEquals(steps >= round, RandomTickRule.extraRuns(steps, round), "steps " + steps + ", round " + round);
            }
        }
    }

    /**
     * With steps from the field clock, a position at 1/4x keeps its ordinary draws on one tick in four and at 4x takes
     * extra draws in rounds 2 to 4 every tick: in total {@code rate / 4} rounds of draws per tick on average.
     */
    @Test
    void roundsOfDrawsPerTickFollowTheRate() {
        int[] rates = {1, 2, 3, 4, 6, 8, 16, 32};
        for (int rate : rates) {
            FieldClocks clocks = new FieldClocks();
            Field f = new Field(A, 0, 64, 0, 8, rate);
            int rounds = 0;
            for (int t = 0; t < 40; t++) {
                clocks.tick(List.of(f), true);
                int steps = clocks.steps(f);
                if (RandomTickRule.ordinaryRuns(steps)) {
                    rounds++;
                }
                for (int r = 2; r <= 9; r++) {
                    if (RandomTickRule.extraRuns(steps, r)) {
                        rounds++;
                    }
                }
            }
            assertEquals(rate * 10, rounds, "rounds of draws over 40 ticks at " + rate + " quarters");
        }
    }

    @Test
    void offsetsCoverTheWholeSectionOncePerTwelveBits() {
        Set<Integer> seen = new HashSet<>();
        for (int bits = 0; bits < 4096; bits++) {
            int x = RandomTickRule.offsetX(bits);
            int y = RandomTickRule.offsetY(bits);
            int z = RandomTickRule.offsetZ(bits);
            assertTrue(x >= 0 && x < 16 && y >= 0 && y < 16 && z >= 0 && z < 16);
            seen.add((x << 8) | (y << 4) | z);
        }
        assertEquals(4096, seen.size());
    }
}
