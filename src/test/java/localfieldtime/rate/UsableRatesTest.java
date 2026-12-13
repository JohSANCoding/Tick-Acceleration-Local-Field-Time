package localfieldtime.rate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsableRatesTest {
    private static final List<Double> DEFAULT_PRESETS = List.of(0.25, 0.5, 2.0, 4.0, 8.0);
    private static final int MAX_8X = 32;
    private static final int MAX_512X = 2048;

    @Test
    void defaultsGiveTheFiveDesignPresetsInOrder() {
        assertEquals(List.of(1, 2, 8, 16, 32), UsableRates.compute(DEFAULT_PRESETS, MAX_8X, false));
    }

    @Test
    void duplicatesAfterConversionCollapseToOneEntry() {
        // [2, 2.0, 4.0] with maxRate 2x: 2 and 2.0 are the same rate, 4.0 is above the maximum.
        List<Number> presets = List.of(2, 2.0, 4.0);
        assertEquals(List.of(8), UsableRates.compute(presets, 8, false));
    }

    @Test
    void reloadWithLowerMaxLeavesNothingAndTheOldSelectionCannotActivate() {
        List<Number> presets = List.of(2, 2.0, 4.0);
        List<Integer> before = UsableRates.compute(presets, 8, false); // maxRate 2x
        assertTrue(UsableRates.contains(before, 8));
        List<Integer> after = UsableRates.compute(presets, 2, false);  // reload: maxRate 0.5x
        assertEquals(List.of(), after);
        assertFalse(UsableRates.contains(after, 8), "the previously selected 2x must no longer be usable");
    }

    @Test
    void ratesAboveEightAppearOnlyWithTheExperimentalFlag() {
        List<Double> presets = List.of(4.0, 16.0, 64.0, 512.0);
        assertEquals(List.of(16), UsableRates.compute(presets, MAX_512X, false));
        assertEquals(List.of(16, 64, 256, 2048), UsableRates.compute(presets, MAX_512X, true));
        // maxRate still applies with the flag.
        assertEquals(List.of(16, 64), UsableRates.compute(presets, 128, true));      // maxRate 32x
        assertEquals(List.of(16, 64, 256), UsableRates.compute(presets, 256, true)); // maxRate 64x, inclusive
    }

    @Test
    void firstSeenOrderIsKept() {
        List<Number> presets = List.of(8.0, 0.25, 8, 2.0, 0.25);
        assertEquals(List.of(32, 1, 8), UsableRates.compute(presets, MAX_8X, false));
    }

    @Test
    void invalidAndNormalValuesAreDropped() {
        List<Object> presets = Arrays.asList(1.0, 1, 0.3, -0.25, 0.0, 512.25, Double.NaN, "2.0", null, 0.5);
        assertEquals(List.of(2), UsableRates.compute(presets, MAX_512X, true));
    }

    @Test
    void emptyIsLegal() {
        assertEquals(List.of(), UsableRates.compute(List.of(), MAX_8X, false));
        assertEquals(List.of(), UsableRates.compute(List.of(8.0), 16, false));
        assertFalse(UsableRates.contains(List.of(), 4));
    }

    @Test
    void resultIsImmutable() {
        List<Integer> usable = UsableRates.compute(DEFAULT_PRESETS, MAX_8X, false);
        assertThrows(UnsupportedOperationException.class, () -> usable.add(64));
    }

    @Test
    void containsChecksMembershipOnly() {
        List<Integer> usable = UsableRates.compute(DEFAULT_PRESETS, MAX_8X, false);
        assertTrue(UsableRates.contains(usable, 1));
        assertTrue(UsableRates.contains(usable, 32));
        assertFalse(UsableRates.contains(usable, 4));   // normal speed
        assertFalse(UsableRates.contains(usable, 12));  // 3x is allowed by the limits but is not a preset
    }
}
