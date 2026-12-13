package localfieldtime.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The server tick counter is a signed int; the effective tick reads it as unsigned 32-bit and wraps modulo 2^32. */
class EffectiveTickTest {
    @Test
    void ordinaryCounter() {
        assertEquals(0L, EffectiveTick.of(0, false));
        assertEquals(1L, EffectiveTick.of(0, true));
        assertEquals(1234L, EffectiveTick.of(1234, false));
        assertEquals(1235L, EffectiveTick.of(1234, true));
    }

    @Test
    void counterAtIntegerMaxValue() {
        assertEquals(2_147_483_647L, EffectiveTick.of(Integer.MAX_VALUE, false), "before the snapshot");
        assertEquals(2_147_483_648L, EffectiveTick.of(Integer.MAX_VALUE, true), "after the snapshot");
    }

    @Test
    void counterAtIntegerMinValueContinuesUpwards() {
        assertEquals(2_147_483_648L, EffectiveTick.of(Integer.MIN_VALUE, false), "before the snapshot");
        assertEquals(2_147_483_649L, EffectiveTick.of(Integer.MIN_VALUE, true), "after the snapshot");
        assertEquals(EffectiveTick.of(Integer.MAX_VALUE, true), EffectiveTick.of(Integer.MIN_VALUE, false),
                "the tick after MAX_VALUE is the counter MIN_VALUE");
    }

    @Test
    void wrapFromMinusOneToZero() {
        assertEquals(EffectiveTick.MAX, EffectiveTick.of(-1, false), "counter -1 is 2^32 - 1");
        assertEquals(0L, EffectiveTick.of(-1, true), "the tick after 2^32 - 1 is 0");
        assertEquals(EffectiveTick.of(0, false), EffectiveTick.of(-1, true), "and that is the counter 0");
    }

    @Test
    void everyResultIsValidAndTheRangeIsExact() {
        for (int c : new int[] {0, 1, Integer.MAX_VALUE, Integer.MIN_VALUE, -2, -1}) {
            assertTrue(EffectiveTick.isValid(EffectiveTick.of(c, false)), "counter " + c);
            assertTrue(EffectiveTick.isValid(EffectiveTick.of(c, true)), "counter " + c + " + 1");
        }
        assertEquals(0xFFFF_FFFFL, EffectiveTick.MAX);
        assertTrue(EffectiveTick.isValid(0L));
        assertTrue(EffectiveTick.isValid(EffectiveTick.MAX));
        assertFalse(EffectiveTick.isValid(-1L));
        assertFalse(EffectiveTick.isValid(EffectiveTick.MAX + 1));
    }
}
