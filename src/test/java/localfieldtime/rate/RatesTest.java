package localfieldtime.rate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RatesTest {
    private static final int MAX_8X = 32;
    private static final int MAX_512X = 2048;

    @Test
    void convertsExactQuarterMultiples() {
        assertEquals(OptionalInt.of(1), Rates.toQuarters(0.25));
        assertEquals(OptionalInt.of(2), Rates.toQuarters(0.5));
        assertEquals(OptionalInt.of(4), Rates.toQuarters(1.0));
        assertEquals(OptionalInt.of(16), Rates.toQuarters(4.0));
        assertEquals(OptionalInt.of(32), Rates.toQuarters(8.0));
        assertEquals(OptionalInt.of(33), Rates.toQuarters(8.25));
        assertEquals(OptionalInt.of(2048), Rates.toQuarters(512.0));
        assertEquals(OptionalInt.of(2049), Rates.toQuarters(512.25));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, -0.0, -0.25, -1.0, -8.0, 0.3, 0.1, 1.1, 8.2, 0.125, 1e-9})
    void rejectsZeroNegativeAndNonMultiples(double rate) {
        assertTrue(Rates.toQuarters(rate).isEmpty(), "should reject " + rate);
    }

    @Test
    void rejectsNonFiniteAndHugeValues() {
        assertTrue(Rates.toQuarters(Double.NaN).isEmpty());
        assertTrue(Rates.toQuarters(Double.POSITIVE_INFINITY).isEmpty());
        assertTrue(Rates.toQuarters(Double.NEGATIVE_INFINITY).isEmpty());
        assertTrue(Rates.toQuarters(1e12).isEmpty());
    }

    @Test
    void convertsBackForDisplay() {
        assertEquals(0.25, Rates.toRate(1));
        assertEquals(1.0, Rates.toRate(4));
        assertEquals(2.5, Rates.toRate(10));
        assertEquals(8.0, Rates.toRate(32));
        assertEquals(512.0, Rates.toRate(2048));
        for (int q = 1; q <= 2048; q++) {
            assertEquals(OptionalInt.of(q), Rates.toQuarters(Rates.toRate(q)));
        }
    }

    @Test
    void plainTextIsTheMultiplierWithoutTrailingZeros() {
        assertEquals("4x", Rates.plainText(16));
        assertEquals("2x", Rates.plainText(8));
        assertEquals("2.5x", Rates.plainText(10));
        assertEquals("0.25x", Rates.plainText(1));
        assertEquals("10x", Rates.plainText(40));
        assertEquals("512x", Rates.plainText(2048));
    }

    @Test
    void normalSpeedIsNeverAllowed() {
        assertFalse(Rates.isAllowed(4, MAX_8X, false));
        assertFalse(Rates.isAllowed(4, MAX_512X, true));
    }

    @Test
    void nonPositiveIsNeverAllowed() {
        assertFalse(Rates.isAllowed(0, MAX_512X, true));
        assertFalse(Rates.isAllowed(-1, MAX_512X, true));
    }

    @Test
    void defaultsAllowQuarterThroughEight() {
        assertTrue(Rates.isAllowed(1, MAX_8X, false));   // 0.25x
        assertTrue(Rates.isAllowed(2, MAX_8X, false));   // 0.5x
        assertTrue(Rates.isAllowed(8, MAX_8X, false));   // 2x
        assertTrue(Rates.isAllowed(16, MAX_8X, false));  // 4x
        assertTrue(Rates.isAllowed(32, MAX_8X, false));  // 8x
        assertFalse(Rates.isAllowed(33, MAX_8X, false)); // 8.25x
    }

    @Test
    void aboveMaxIsRejected() {
        assertFalse(Rates.isAllowed(17, 16, false));
        assertFalse(Rates.isAllowed(17, 16, true));
        assertTrue(Rates.isAllowed(16, 16, false));
    }

    @Test
    void aboveEightNeedsExperimental() {
        assertFalse(Rates.isAllowed(33, MAX_512X, false));    // 8.25x
        assertFalse(Rates.isAllowed(2048, MAX_512X, false));  // 512x
        assertTrue(Rates.isAllowed(33, MAX_512X, true));
        assertTrue(Rates.isAllowed(2048, MAX_512X, true));
    }

    @Test
    void above512IsNeverAllowed() {
        assertFalse(Rates.isAllowed(2049, MAX_512X, true));            // 512.25x
        assertFalse(Rates.isAllowed(2049, Integer.MAX_VALUE, true));   // even if max is misconfigured
    }

    @Test
    void validPresetRates() {
        assertTrue(Rates.isValidPresetRate(0.25));
        assertTrue(Rates.isValidPresetRate(8.0));
        assertTrue(Rates.isValidPresetRate(8.25));
        assertTrue(Rates.isValidPresetRate(512.0));
        assertFalse(Rates.isValidPresetRate(512.25));
        assertFalse(Rates.isValidPresetRate(1.0));
        assertFalse(Rates.isValidPresetRate(0.0));
        assertFalse(Rates.isValidPresetRate(-0.25));
        assertFalse(Rates.isValidPresetRate(0.3));
    }
}
