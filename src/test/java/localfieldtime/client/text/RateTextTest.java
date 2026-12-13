package localfieldtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateTextTest {
    @Test
    void quarterAndHalfUseGlyphs() {
        assertEquals("¼×", RateText.multiplier(1)); // 0.25
        assertEquals("½×", RateText.multiplier(2)); // 0.5
    }

    @Test
    void otherRatesArePlainNumbersWithoutTrailingZeros() {
        assertEquals("2×", RateText.multiplier(8));
        assertEquals("2.5×", RateText.multiplier(10));
        assertEquals("4×", RateText.multiplier(16));
        assertEquals("8×", RateText.multiplier(32));
        assertEquals("64×", RateText.multiplier(256));
        assertEquals("512×", RateText.multiplier(2048));
    }

    @Test
    void otherFractionsAreDecimals() {
        assertEquals("0.75×", RateText.multiplier(3));
        assertEquals("1.25×", RateText.multiplier(5));
        assertEquals("1.5×", RateText.multiplier(6));
        assertEquals("10×", RateText.multiplier(40));
        assertEquals("100×", RateText.multiplier(400));
    }

    @Test
    void nonPositiveRateIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> RateText.multiplier(0));
        assertThrows(IllegalArgumentException.class, () -> RateText.multiplier(-4));
    }

    @Test
    void fastMeansAboveNormal() {
        assertTrue(RateText.isFast(5));
        assertTrue(RateText.isFast(2048));
        assertFalse(RateText.isFast(3));
        assertFalse(RateText.isFast(1));
    }

    @Test
    void numbers() {
        assertEquals("8", RateText.number(8.0));
        assertEquals("8.5", RateText.number(8.5));
        assertEquals("32", RateText.number(32));
        assertEquals("0", RateText.number(0.0));
        assertEquals("100", RateText.number(100.0));
        assertThrows(IllegalArgumentException.class, () -> RateText.number(Double.NaN));
    }
}
