package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import localfieldtime.field.ActivationResult;
import org.junit.jupiter.api.Test;

class RejectionReasonTest {
    @Test
    void activationOutcomesMapToReasons() {
        assertEquals(RejectionReason.NONE, RejectionReason.of(ActivationResult.ACTIVATED));
        assertEquals(RejectionReason.NONE, RejectionReason.of(ActivationResult.RATE_CHANGED));
        assertEquals(RejectionReason.NONE, RejectionReason.of(ActivationResult.UNCHANGED));
        assertEquals(RejectionReason.NOT_AUTHORISED, RejectionReason.of(ActivationResult.REJECTED_NOT_AUTHORISED));
        assertEquals(RejectionReason.RATE_NOT_USABLE, RejectionReason.of(ActivationResult.REJECTED_RATE_NOT_USABLE));
        assertEquals(RejectionReason.DIMENSION_FULL, RejectionReason.of(ActivationResult.REJECTED_DIMENSION_FULL));
        assertEquals(RejectionReason.NOT_ALIVE, RejectionReason.of(ActivationResult.REJECTED_NOT_ALIVE));
    }

    @Test
    void mappingAgreesWithActivationSuccess() {
        for (ActivationResult r : ActivationResult.values()) {
            assertEquals(!r.isSuccess(), RejectionReason.of(r).isRejection(), r.name());
        }
    }

    @Test
    void onlyNoneIsNotARejection() {
        for (RejectionReason r : RejectionReason.values()) {
            assertEquals(r != RejectionReason.NONE, r.isRejection(), r.name());
        }
        assertFalse(RejectionReason.NONE.isRejection());
        assertTrue(RejectionReason.STALE.isRejection());
    }

    @Test
    void wireIdsArePinnedAndRoundTrip() {
        assertEquals(0, RejectionReason.NONE.id());
        assertEquals(1, RejectionReason.NOT_AUTHORISED.id());
        assertEquals(2, RejectionReason.RATE_NOT_USABLE.id());
        assertEquals(3, RejectionReason.DIMENSION_FULL.id());
        assertEquals(4, RejectionReason.STALE.id());
        assertEquals(5, RejectionReason.NOT_ALIVE.id());
        assertEquals(6, RejectionReason.values().length);
        Set<Integer> ids = new HashSet<>();
        for (RejectionReason r : RejectionReason.values()) {
            assertTrue(ids.add(r.id()), "duplicate id " + r.id());
            assertSame(r, RejectionReason.byId(r.id()));
        }
    }

    @Test
    void unknownIdsAreNull() {
        assertNull(RejectionReason.byId(-1));
        assertNull(RejectionReason.byId(6));
        assertNull(RejectionReason.byId(Integer.MAX_VALUE));
        assertNull(RejectionReason.byId(Integer.MIN_VALUE));
    }
}
