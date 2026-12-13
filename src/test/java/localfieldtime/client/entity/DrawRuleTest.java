package localfieldtime.client.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DrawRuleTest {
    @Test
    void onlyRatesBelowNormalAreSlow() {
        assertTrue(DrawRule.slow(1));
        assertTrue(DrawRule.slow(2));
        assertFalse(DrawRule.slow(4));
        assertFalse(DrawRule.slow(8));
    }

    @Test
    void lagPartialAtQuarterSpeed() {
        assertEquals(1.0F, DrawRule.lagPartial(2, 1, false, 0.5F), "holds before the first step");
        assertEquals(0.125F, DrawRule.lagPartial(0, 1, true, 0.5F));
        assertEquals(0.875F, DrawRule.lagPartial(3, 1, true, 0.5F));
        assertEquals(1.0F, DrawRule.lagPartial(3, 1, true, 1.0F));
        assertEquals(0.5F, DrawRule.lagPartial(3, 8, true, 0.5F), "vanilla at fast rates");
    }

    @Test
    void leadPartialAndShift() {
        assertEquals(1.0F, DrawRule.leadPartial(1, 1, 0, 0.5F), "no step: partial 1");
        assertEquals(0.375, DrawRule.leadShift(1, 1, 0, 1.0, 0.5F), 1e-9);
        assertEquals(0.2, DrawRule.leadShift(1, 1, 0, 0.2, 0.5F), 1e-9, "limited by a block");
        assertEquals(0.875F, DrawRule.leadPartial(3, 1, 1, 0.5F), "step: g");
        assertEquals(0.0, DrawRule.leadShift(3, 1, 1, 1.0, 0.5F), "no shift on a step tick");
        assertEquals(0.75F, DrawRule.leadPartial(2, 2, 1, 0.5F));
        assertEquals(0.25F, DrawRule.leadPartial(0, 4, 1, 0.25F), "vanilla at normal speed");
        assertEquals(0.0, DrawRule.leadShift(0, 4, 0, 1.0, 0.25F));
    }

    @Test
    void fractionAlongProjectsAndClamps() {
        assertEquals(0.25, DrawRule.fractionAlong(1, 1, 1, 4, 0, 0, 2, 5, 5), 1e-9);
        assertEquals(0.0, DrawRule.fractionAlong(0, 0, 0, 1, 0, 0, -3, 0, 0), 1e-9);
        assertEquals(1.0, DrawRule.fractionAlong(0, 0, 0, 1, 0, 0, 3, 0, 0), 1e-9);
        assertEquals(1.0, DrawRule.fractionAlong(0, 0, 0, 0, 0, 0, 3, 0, 0), 1e-9, "zero velocity");
    }
}
