package localtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import localtime.field.Field;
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

    @Test
    void replyNewerThanFieldListWins() {
        // The reply turned the own field off; the list still has it: nothing shown, not a field the server turned off.
        assertNull(HudLine.of(ME, false, 0, 8, field(ME, 16)));
        // The reply changed the rate to 8x; the list still says 4x: the reply's rate is shown.
        assertEquals("FAST 8× · 8 m", text(HudLine.of(ME, true, 32, 8, field(ME, 16))));
    }
}
