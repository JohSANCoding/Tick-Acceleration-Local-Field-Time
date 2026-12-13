package localfieldtime.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FieldRegistryChangeListenerTest {
    private static final String OVERWORLD = "overworld";
    private static final String NETHER = "nether";
    private static final IntPredicate DEFAULT_PRESETS = q -> q == 1 || q == 2 || q == 8 || q == 16 || q == 32;

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    private final FieldRegistry<String> registry = new FieldRegistry<>();
    private final List<String> changes = new ArrayList<>();

    @BeforeEach
    void listen() {
        registry.setChangeListener(changes::add);
    }

    @Test
    void activationNotifiesItsDimension() {
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        assertEquals(List.of(OVERWORLD), changes);
    }

    @Test
    void rateChangeNotifiesItsDimension() {
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        changes.clear();
        assertEquals(ActivationResult.RATE_CHANGED, registry.activate(A, OVERWORLD, 32, 4, DEFAULT_PRESETS));
        assertEquals(List.of(OVERWORLD), changes);
    }

    @Test
    void unchangedAndRejectedActivationsDoNotNotify() {
        registry.activate(A, OVERWORLD, 16, 1, DEFAULT_PRESETS);
        changes.clear();
        assertEquals(ActivationResult.UNCHANGED, registry.activate(A, OVERWORLD, 16, 1, DEFAULT_PRESETS));
        assertEquals(ActivationResult.REJECTED_RATE_NOT_USABLE, registry.activate(A, OVERWORLD, 12, 1, DEFAULT_PRESETS));
        assertEquals(ActivationResult.REJECTED_DIMENSION_FULL, registry.activate(B, OVERWORLD, 16, 1, DEFAULT_PRESETS));
        assertEquals(List.of(), changes);
    }

    @Test
    void deactivationNotifiesOnlyWhenAFieldWasRemoved() {
        registry.activate(A, NETHER, 16, 4, DEFAULT_PRESETS);
        changes.clear();
        registry.deactivate(B);
        assertEquals(List.of(), changes);
        registry.deactivate(A);
        assertEquals(List.of(NETHER), changes);
        registry.deactivate(A);
        assertEquals(List.of(NETHER), changes);
    }

    @Test
    void moveBetweenDimensionsNotifiesBothOldFirst() {
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        changes.clear();
        assertEquals(ActivationResult.ACTIVATED, registry.activate(A, NETHER, 16, 4, DEFAULT_PRESETS));
        assertEquals(List.of(OVERWORLD, NETHER), changes);
    }

    @Test
    void listenerSeesTheStateAfterTheChange() {
        List<Integer> counts = new ArrayList<>();
        registry.setChangeListener(d -> counts.add(registry.countIn(d)));
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        registry.activate(B, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        registry.deactivate(A);
        assertEquals(List.of(1, 2, 1), counts);
    }

    @Test
    void clearNotifiesEveryDimensionThatHadFields() {
        registry.activate(A, OVERWORLD, 16, 4, DEFAULT_PRESETS);
        registry.activate(B, NETHER, 16, 4, DEFAULT_PRESETS);
        changes.clear();
        registry.clear();
        assertEquals(Set.of(OVERWORLD, NETHER), new HashSet<>(changes));
        assertEquals(2, changes.size());
        changes.clear();
        registry.clear();
        assertEquals(List.of(), changes);
    }

    @Test
    void nullListenerIsRejected() {
        assertThrows(NullPointerException.class, () -> registry.setChangeListener(null));
    }
}
