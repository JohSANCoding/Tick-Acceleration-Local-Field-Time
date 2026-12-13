package localfieldtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import localfieldtime.field.Field;
import org.junit.jupiter.api.Test;

class HudLineTest {
    private static final UUID ME = new UUID(0, 5);
    private static final UUID OTHER = new UUID(0, 9);

    private static Field field(UUID owner, int rate) {
        return new Field(owner, 0, 64, 0, 8, rate);
    }

    private static String text(HudLine line) {
        return EnUs.render(line.message());
    }

    @Test
    void ownFastField() {
        HudLine line = HudLine.of(ME, true, 16, 8, field(ME, 16));
        assertEquals(HudLine.Kind.OWN, line.kind());
        assertTrue(line.fast());
        assertEquals("FAST 4× · 8 m", text(line));
    }

    @Test
    void ownSlowField() {
        HudLine line = HudLine.of(ME, true, 1, 8, field(ME, 1));
        assertEquals(HudLine.Kind.OWN, line.kind());
        assertFalse(line.fast());
        assertEquals("SLOW ¼× · 8 m", text(line));
    }

    @Test
    void ownHalfAndEightTimes() {
        assertEquals("SLOW ½× · 8 m", text(HudLine.of(ME, true, 2, 8, field(ME, 2))));
        assertEquals("FAST 8× · 8 m", text(HudLine.of(ME, true, 32, 8, field(ME, 32))));
        assertEquals("FAST 2.5× · 8 m", text(HudLine.of(ME, true, 10, 8, field(ME, 10))));
        assertEquals("FAST 512× · 8 m", text(HudLine.of(ME, true, 2048, 8, field(ME, 2048))));
    }

    @Test
    void radiusComesFromTheGoverningField() {
        Field wide = new Field(OTHER, 0, 64, 0, 12, 8);
        assertEquals("FAST 2× · 12 m · another player's field", text(HudLine.of(ME, false, 0, 8, wide)));
    }

    @Test
    void anotherPlayersFieldWithOwnOff() {
        HudLine line = HudLine.of(ME, false, 0, 8, field(OTHER, 8));
        assertEquals(HudLine.Kind.OTHER, line.kind());
        assertTrue(line.fast());
        assertEquals("FAST 2× · 8 m · another player's field", text(line));
        assertEquals("SLOW ½× · 8 m · another player's field", text(HudLine.of(ME, false, 0, 8, field(OTHER, 2))));
    }

    @Test
    void anotherFieldOverridesOwn() {
        HudLine line = HudLine.of(ME, true, 16, 8, field(OTHER, 2));
        assertEquals(HudLine.Kind.OVERRIDDEN, line.kind());
        assertFalse(line.fast());
        assertEquals("SLOW ½× · 8 m · another field overrides your 4×", text(line));
        assertEquals("FAST 8× · 8 m · another field overrides your ¼×",
                text(HudLine.of(ME, true, 1, 8, field(OTHER, 32))));
    }

    @Test
    void nothingWhenNoFieldAndOwnOff() {
        assertNull(HudLine.of(ME, false, 0, 8, null));
        assertNull(HudLine.of(ME, false, 0, 0, null));
    }

    @Test
    void ownOnBeforeFieldListArrivesUsesOwnRateAndServerRadius() {
        HudLine line = HudLine.of(ME, true, 16, 8, null);
        assertEquals(HudLine.Kind.OWN, line.kind());
        assertEquals("FAST 4× · 8 m", text(line));
        // Without settings there is no radius to show.
        assertNull(HudLine.of(ME, true, 16, 0, null));
    }

    // ---- resolve: the current own state substituted for the list's own entry ----

    /** The local player stands at (0, 64, 0). */
    private static HudLine at(boolean ownActive, int ownRate, List<Field> fields) {
        return HudLine.resolve(ME, ownActive, ownRate, 8, fields, 0, 64, 0);
    }

    @Test
    void replyTurningOnNewerThanListIsNotOverriddenByANearbyField() {
        // Another 2x field centred two blocks away covers the player; the own 4x reply arrived before the list.
        List<Field> stale = List.of(new Field(OTHER, 2, 64, 0, 8, 8));
        HudLine line = at(true, 16, stale);
        assertEquals(HudLine.Kind.OWN, line.kind());
        assertEquals("FAST 4× · 8 m", text(line));
    }

    @Test
    void replyTurningOffNewerThanListShowsTheOtherFieldThatCoversThePlayer() {
        // The list still has the own 4x entry (which won, at distance zero) and another 2x field two blocks away.
        List<Field> stale = List.of(new Field(ME, 0, 64, 0, 8, 16), new Field(OTHER, 2, 64, 0, 8, 8));
        HudLine line = at(false, 0, stale);
        assertEquals(HudLine.Kind.OTHER, line.kind());
        assertEquals("FAST 2× · 8 m · another player's field", text(line));
        // With nothing else around, off shows nothing.
        assertNull(at(false, 0, List.of(new Field(ME, 0, 64, 0, 8, 16))));
    }

    @Test
    void replyChangingTheRateNewerThanListShowsTheNewRate() {
        HudLine line = at(true, 32, List.of(new Field(ME, 0, 64, 0, 8, 16)));
        assertEquals("FAST 8× · 8 m", text(line));
    }

    @Test
    void listNewerThanReplyIsUsedAsIs() {
        // The own state already follows the list (ClientFieldState takes the newer); own entry substituted in place.
        assertEquals(HudLine.Kind.OWN, at(true, 16, List.of(new Field(ME, 0, 64, 0, 8, 16))).kind());
        assertEquals(HudLine.Kind.OVERRIDDEN,
                at(true, 16, List.of(new Field(ME, 0, 64, 0, 8, 16), new Field(new UUID(0, 1), 0, 64, 0, 8, 2)))
                        .kind(), "a coincident field with a lower UUID governs");
        assertEquals(HudLine.Kind.OWN,
                at(true, 16, List.of(new Field(ME, 0, 64, 0, 8, 16), new Field(OTHER, 0, 64, 0, 8, 2))).kind(),
                "a coincident field with a higher UUID does not");
    }

    @Test
    void coincidentCentreTieGoesToTheLowerSignedUuid() {
        // Signed order: a UUID with a negative most-significant half sorts before ME (0, 5).
        UUID lower = new UUID(-1L, 0L);
        UUID higher = new UUID(0L, 9L);
        HudLine lost = at(true, 16, List.of(new Field(lower, 0, 64, 0, 8, 2)));
        assertEquals(HudLine.Kind.OVERRIDDEN, lost.kind());
        assertEquals("SLOW ½× · 8 m · another field overrides your 4×", text(lost));
        HudLine won = at(true, 16, List.of(new Field(higher, 0, 64, 0, 8, 2)));
        assertEquals(HudLine.Kind.OWN, won.kind());
        // Not coincident: the own field at distance zero wins whatever the UUIDs.
        assertEquals(HudLine.Kind.OWN, at(true, 16, List.of(new Field(lower, 0.001, 64, 0, 8, 2))).kind());
    }

    @Test
    void ownOnWithoutAnyListUsesTheServersRadius() {
        assertEquals("FAST 4× · 8 m", text(at(true, 16, List.of())));
        assertNull(at(false, 0, List.of()));
        // Settings unknown: the list's own entry lends its radius; with neither there is nothing to show.
        assertEquals("FAST 4× · 6 m",
                text(HudLine.resolve(ME, true, 16, 0, List.of(new Field(ME, 0, 64, 0, 6, 16)), 0, 64, 0)));
        assertNull(HudLine.resolve(ME, true, 16, 0, List.of(), 0, 64, 0));
    }

    @Test
    void anotherFieldOutOfReachIsIgnored() {
        assertNull(at(false, 0, List.of(new Field(OTHER, 20, 64, 0, 8, 8))));
        assertEquals(HudLine.Kind.OWN, at(true, 16, List.of(new Field(OTHER, 20, 64, 0, 8, 8))).kind());
    }

    @Test
    void replyNewerThanFieldListWins() {
        // The reply turned the own field off; the list still has it: nothing shown, not a field the server turned off.
        assertNull(HudLine.of(ME, false, 0, 8, field(ME, 16)));
        // The reply changed the rate to 8x; the list still says 4x: the reply's rate is shown.
        assertEquals("FAST 8× · 8 m", text(HudLine.of(ME, true, 32, 8, field(ME, 16))));
    }
}
