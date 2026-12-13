package localfieldtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.UUID;
import localfieldtime.field.Field;
import org.junit.jupiter.api.Test;

class HudLineCacheTest {
    private static final UUID ME = new UUID(0, 5);
    private static final UUID OTHER = new UUID(0, 9);

    private int builds;
    private final HudLineCache<StringBuilder> cache = new HudLineCache<>(line -> {
        builds++;
        return new StringBuilder(EnUs.render(line.message()));
    });

    private static HudLine at(double x, boolean ownActive, int ownRate, List<Field> fields) {
        return HudLine.resolve(ME, ownActive, ownRate, 8, fields, x, 64, 0);
    }

    @Test
    void unchangedLineIsNotRebuiltWhileThePlayerMoves() {
        List<Field> other = List.of(new Field(OTHER, 0, 64, 0, 8, 8));
        StringBuilder first = cache.update(at(0, false, 0, other));
        for (double x = 0.1; x < 7; x += 0.5) { // walks inside the other field: same line every tick
            assertSame(first, cache.update(at(x, false, 0, other)));
        }
        assertEquals(1, builds);
        assertEquals("FAST 2× · 8 m · another player's field", first.toString());
    }

    @Test
    void eachShownChangeRebuilds() {
        List<Field> other = List.of(new Field(OTHER, 0, 64, 0, 8, 8));
        StringBuilder a = cache.update(at(0, false, 0, other)); // OTHER 2x
        StringBuilder b = cache.update(at(0, false, 0, List.of(new Field(OTHER, 0, 64, 0, 8, 2)))); // rate
        StringBuilder c = cache.update(at(0, false, 0, List.of(new Field(OTHER, 0, 64, 0, 12, 2)))); // radius
        StringBuilder d = cache.update(HudLine.resolve(ME, true, 16, 8,
                List.of(new Field(new UUID(0, 1), 0, 64, 0, 12, 2)), 0, 64, 0)); // kind: overridden, own 4x
        StringBuilder e = cache.update(HudLine.resolve(ME, true, 32, 8,
                List.of(new Field(new UUID(0, 1), 0, 64, 0, 12, 2)), 0, 64, 0)); // overridden own rate
        assertEquals(5, builds);
        assertNotSame(a, b);
        assertEquals("SLOW ½× · 12 m · another field overrides your 8×", e.toString());
        assertNotSame(d, e);
        assertEquals("SLOW ½× · 12 m · another player's field", c.toString());
    }

    @Test
    void noLineClearsAndTheNextLineIsBuiltAgain() {
        cache.update(at(0, true, 16, List.of()));
        assertNull(cache.update(null));
        assertNull(cache.line());
        assertNull(cache.rendered());
        cache.update(at(0, true, 16, List.of()));
        assertEquals(2, builds);
    }

    @Test
    void clearOnRespawnOrTransferForgetsTheLine() {
        cache.update(at(0, true, 16, List.of()));
        cache.clear();
        assertNull(cache.line());
        assertNull(cache.rendered());
        cache.update(at(0, true, 16, List.of()));
        assertEquals(2, builds, "rebuilt after a clear even if the same line returns");
    }
}
