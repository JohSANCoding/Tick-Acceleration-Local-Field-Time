package localtime.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The radius (1 to 32) and maxFieldsPerDimension (1 to Integer.MAX_VALUE) checks used by ServerConfig. */
class ConfigChecksTest {
    private static boolean radius(Object v) {
        return ConfigChecks.isWholeInRange(v, 1, 32);
    }

    private static boolean maxFields(Object v) {
        return ConfigChecks.isWholeInRange(v, 1, Integer.MAX_VALUE);
    }

    /** W5a, rule O3: overloadBudgetMs, a whole number of milliseconds from 0 (off) to 1000; default 30. */
    private static boolean overloadBudget(Object v) {
        return ConfigChecks.isWholeInRange(v, ServerConfig.MIN_OVERLOAD_BUDGET_MS, ServerConfig.MAX_OVERLOAD_BUDGET_MS);
    }

    @Test
    void overloadBudgetAcceptsZeroTheDefaultAndTheMaximum() {
        assertTrue(overloadBudget(0));
        assertTrue(overloadBudget(ServerConfig.DEFAULT_OVERLOAD_BUDGET_MS));
        assertTrue(overloadBudget(30.0));
        assertTrue(overloadBudget(1000));
        assertTrue(overloadBudget(1000L));
    }

    @Test
    void overloadBudgetRejectsNegativeFractionalAndTooLarge() {
        assertFalse(overloadBudget(-1));
        assertFalse(overloadBudget(1001));
        assertFalse(overloadBudget(30.5));
        assertFalse(overloadBudget(Double.NaN));
        assertFalse(overloadBudget("30"));
        assertFalse(overloadBudget(null));
    }

    @Test
    void radiusAcceptsWholeNumbersAndBothEndpoints() {
        assertTrue(radius(1));
        assertTrue(radius(8));
        assertTrue(radius(32));
        assertTrue(radius(8L));
        assertTrue(radius(8.0));  // a whole TOML float is still a whole number
        assertTrue(radius(1.0));
        assertTrue(radius(32.0));
    }

    @ParameterizedTest
    @ValueSource(doubles = {8.9, 8.5, 1.5, 31.999, 32.5, 0.999, 1.0000001, 0.0, 33.0, -1.0, Double.NaN,
            Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void radiusRejectsFractionalAndOutOfRangeFloats(double v) {
        assertFalse(radius(v), "should reject " + v);
    }

    @Test
    void radiusRejectsOutOfRangeIntegersAndNonNumbers() {
        assertFalse(radius(0));
        assertFalse(radius(33));
        assertFalse(radius(-8));
        assertFalse(radius(Long.MAX_VALUE));
        assertFalse(radius("8"));
        assertFalse(radius(null));
        assertFalse(radius(true));
    }

    @Test
    void maxFieldsAcceptsBothEndpoints() {
        assertTrue(maxFields(1));
        assertTrue(maxFields(4));
        assertTrue(maxFields(Integer.MAX_VALUE));
        assertTrue(maxFields((long) Integer.MAX_VALUE));
        assertTrue(maxFields(4.0));
    }

    @Test
    void maxFieldsRejectsFractionalAndOutOfRange() {
        assertFalse(maxFields(4.5));
        assertFalse(maxFields(1.5));
        assertFalse(maxFields(0.5));
        assertFalse(maxFields(0));
        assertFalse(maxFields(-1));
        assertFalse(maxFields((long) Integer.MAX_VALUE + 1));
        assertFalse(maxFields(2147483648.0));
        assertFalse(maxFields(Double.NaN));
        assertFalse(maxFields("4"));
    }

    @Test
    void boundsAtExactly2To53AreAccepted() {
        long limit = 1L << 53;
        assertTrue(ConfigChecks.isWholeInRange(limit, -limit, limit));
        assertTrue(ConfigChecks.isWholeInRange((double) -limit, -limit, limit));
        assertTrue(ConfigChecks.isWholeInRange(5, 5, 5)); // min == max is a valid range
    }

    @Test
    void boundsBeyond2To53AreRefused() {
        long limit = 1L << 53;
        assertThrows(IllegalArgumentException.class, () -> ConfigChecks.isWholeInRange(1, 0, limit + 1));
        assertThrows(IllegalArgumentException.class, () -> ConfigChecks.isWholeInRange(1, -limit - 1, 10));
        assertThrows(IllegalArgumentException.class, () -> ConfigChecks.isWholeInRange(1, 0, Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> ConfigChecks.isWholeInRange(1, Long.MIN_VALUE, 10));
        assertThrows(IllegalArgumentException.class,
                () -> ConfigChecks.isWholeInRange(1, limit + 1, limit + 2));
    }

    @Test
    void minAboveMaxIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> ConfigChecks.isWholeInRange(5, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> ConfigChecks.isWholeInRange("x", 1, 0));
    }
}
