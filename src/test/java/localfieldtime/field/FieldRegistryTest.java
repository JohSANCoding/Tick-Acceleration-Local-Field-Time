package localfieldtime.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FieldRegistryTest {
    private static final String OVERWORLD = "overworld";
    private static final String NETHER = "nether";
    private static final IntPredicate DEFAULT_PRESETS = q -> q == 1 || q == 2 || q == 8 || q == 16 || q == 32;
    private static final IntPredicate NOTHING_USABLE = q -> false;

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);

    private final FieldRegistry<String> registry = new FieldRegistry<>();

    @Test
    void activationAndRateChangeCountOnce() {
        assertEquals(ActivationResult.ACTIVATED, registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS));
        assertEquals(1, registry.countIn(OVERWORLD));
        assertEquals(ActivationResult.RATE_CHANGED, registry.activate(A, OVERWORLD, 1, 4, DEFAULT_PRESETS));
        assertEquals(1, registry.countIn(OVERWORLD));
        assertEquals(1, registry.get(A).rateQuarters());
        assertEquals(ActivationResult.UNCHANGED, registry.activate(A, OVERWORLD, 1, 4, DEFAULT_PRESETS));
        assertEquals(1, registry.size());
    }

    @Test
    void limitPerDimensionRejectsTheExcessActivation() {
        assertEquals(ActivationResult.ACTIVATED, registry.activate(A, OVERWORLD, 16, 2, DEFAULT_PRESETS));
        assertEquals(ActivationResult.ACTIVATED, registry.activate(B, OVERWORLD, 16, 2, DEFAULT_PRESETS));
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL, registry.activate(C, OVERWORLD, 16, 2, DEFAULT_PRESETS));
        assertFalse(registry.isActive(C));
        assertEquals(2, registry.countIn(OVERWORLD));
        // An owner already counted can still change rate at the limit.
        assertEquals(ActivationResult.RATE_CHANGED, registry.activate(A, OVERWORLD, 2, 2, DEFAULT_PRESETS));
        // The limit is per dimension.
        assertEquals(ActivationResult.ACTIVATED, registry.activate(C, NETHER, 16, 2, DEFAULT_PRESETS));
        // Freeing a slot lets the next activation in.
        registry.deactivate(B);
        assertEquals(ActivationResult.ACTIVATED, registry.activate(B, NETHER, 16, 2, DEFAULT_PRESETS));
        assertEquals(1, registry.countIn(OVERWORLD));
        assertEquals(2, registry.countIn(NETHER));
    }

    /** The GameTest's sequence: fill to the limit, reject the excess, free a held slot, then admit the excess. */
    @ParameterizedTest
    @ValueSource(ints = {1, 4})
    void freeingAHeldSlotAdmitsTheRejectedOwner(int limit) {
        List<UUID> owners = new ArrayList<>();
        for (int i = 0; i <= limit; i++) {
            owners.add(new UUID(1, i));
        }
        for (int i = 0; i < limit; i++) {
            assertEquals(ActivationResult.ACTIVATED,
                    registry.activate(owners.get(i), OVERWORLD, 16, limit, DEFAULT_PRESETS), "activation " + i);
        }
        UUID excess = owners.get(limit);
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL,
                registry.activate(excess, OVERWORLD, 16, limit, DEFAULT_PRESETS));
        assertFalse(registry.deactivate(excess), "the rejected owner holds no field, so this frees nothing");
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL,
                registry.activate(excess, OVERWORLD, 16, limit, DEFAULT_PRESETS));
        assertTrue(registry.deactivate(owners.get(0)), "an owner who holds a field frees a slot");
        assertEquals(ActivationResult.ACTIVATED, registry.activate(excess, OVERWORLD, 16, limit, DEFAULT_PRESETS));
        assertEquals(limit, registry.countIn(OVERWORLD));
    }

    @Test
    void limitBelowOneRejectsEveryNewActivation() {
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL, registry.activate(A, OVERWORLD, 16, 0, DEFAULT_PRESETS));
        assertTrue(registry.isEmpty());
    }

    @Test
    void unusableRateIsRejectedAndChangesNothing() {
        assertEquals(ActivationResult.REJECTED_RATE_NOT_USABLE, registry.activate(A, OVERWORLD, 4, 4, DEFAULT_PRESETS));
        assertEquals(ActivationResult.REJECTED_RATE_NOT_USABLE, registry.activate(A, OVERWORLD, 64, 4, DEFAULT_PRESETS));
        assertEquals(ActivationResult.REJECTED_RATE_NOT_USABLE, registry.activate(A, OVERWORLD, 16, 4, NOTHING_USABLE));
        assertTrue(registry.isEmpty());

        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        assertEquals(ActivationResult.REJECTED_RATE_NOT_USABLE, registry.activate(A, OVERWORLD, 3, 4, DEFAULT_PRESETS));
        assertEquals(16, registry.get(A).rateQuarters(), "a rejected rate change keeps the old rate");
    }

    @Test
    void rateIsCheckedBeforeTheLimit() {
        registry.activate(A, OVERWORLD, 16, 1, DEFAULT_PRESETS);
        assertEquals(ActivationResult.REJECTED_RATE_NOT_USABLE, registry.activate(B, OVERWORLD, 3, 1, DEFAULT_PRESETS));
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL, registry.activate(B, OVERWORLD, 16, 1, DEFAULT_PRESETS));
    }

    @Test
    void deactivationAlwaysSucceedsAndIsIdempotent() {
        assertFalse(registry.deactivate(A), "nothing to turn off is still not an error");
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        assertTrue(registry.deactivate(A));
        assertFalse(registry.deactivate(A));
        assertFalse(registry.isActive(A));
        assertFalse(registry.hasAnyIn(OVERWORLD));
        assertEquals(0, registry.countIn(OVERWORLD));
    }

    @Test
    void dropOneOwnerLeavesTheOthers() {
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        registry.activate(B, OVERWORLD, 1, 4, DEFAULT_PRESETS);
        registry.activate(C, NETHER, 2, 4, DEFAULT_PRESETS);
        registry.deactivate(B);
        assertTrue(registry.isActive(A));
        assertTrue(registry.isActive(C));
        assertNull(registry.get(B));
        assertEquals(List.of(new FieldRegistry.ActiveField<>(A, OVERWORLD, 16)), registry.activeIn(OVERWORLD));
    }

    @Test
    void clearDropsEverything() {
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        registry.activate(C, NETHER, 2, 4, DEFAULT_PRESETS);
        registry.clear();
        assertTrue(registry.isEmpty());
        assertFalse(registry.hasAnyIn(OVERWORLD));
        assertFalse(registry.hasAnyIn(NETHER));
        assertEquals(List.of(), registry.activeIn(OVERWORLD));
        assertEquals(ActivationResult.ACTIVATED, registry.activate(A, OVERWORLD, 16, 1, DEFAULT_PRESETS));
    }

    @Test
    void activatingInAnotherDimensionMovesTheField() {
        registry.activate(A, OVERWORLD, 16, 1, DEFAULT_PRESETS);
        assertEquals(ActivationResult.ACTIVATED, registry.activate(A, NETHER, 2, 1, DEFAULT_PRESETS));
        assertEquals(0, registry.countIn(OVERWORLD));
        assertEquals(1, registry.countIn(NETHER));
        assertEquals(new FieldRegistry.ActiveField<>(A, NETHER, 2), registry.get(A));
        assertEquals(1, registry.size());
    }

    @Test
    void movingIntoAFullDimensionIsRejectedAndKeepsTheOldField() {
        registry.activate(A, OVERWORLD, 16, 1, DEFAULT_PRESETS);
        registry.activate(B, NETHER, 16, 1, DEFAULT_PRESETS);
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL, registry.activate(A, NETHER, 2, 1, DEFAULT_PRESETS));
        assertEquals(new FieldRegistry.ActiveField<>(A, OVERWORLD, 16), registry.get(A));
    }

    @Test
    void activeInIsACopyInActivationOrder() {
        registry.activate(B, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        registry.activate(A, OVERWORLD, 1, 4, DEFAULT_PRESETS);
        registry.activate(B, OVERWORLD, 2, 4, DEFAULT_PRESETS); // rate change keeps position
        List<FieldRegistry.ActiveField<String>> snapshot = registry.activeIn(OVERWORLD);
        assertEquals(List.of(B, A), snapshot.stream().map(FieldRegistry.ActiveField::owner).toList());
        for (FieldRegistry.ActiveField<String> f : snapshot) {
            registry.deactivate(f.owner()); // safe while iterating the copy
        }
        assertTrue(registry.isEmpty());
        assertEquals(2, snapshot.size());
    }
}
