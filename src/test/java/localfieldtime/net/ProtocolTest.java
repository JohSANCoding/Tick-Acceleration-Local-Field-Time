package localfieldtime.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProtocolTest {
    @Test
    void versionAndBounds() {
        assertEquals("1", Protocol.VERSION);
        assertEquals(2048, Protocol.MAX_RATE_QUARTERS);
        assertEquals(32, Protocol.MAX_RADIUS);
        assertEquals(localfieldtime.config.ServerConfig.MAX_RADIUS, Protocol.MAX_RADIUS, "one shared constant");
    }

    @ParameterizedTest
    @ValueSource(strings = {"minecraft:overworld", "minecraft:the_nether", "a:b", "my-mod.x:dims/sub_1.2-3"})
    void validDimensionIds(String id) {
        assertTrue(Protocol.isDimensionId(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "overworld", ":overworld", "minecraft:", "Minecraft:overworld", "minecraft:Over",
            "a/b:c", "a:b:c", "a :b", "a:b c", "a:\u00e9"})
    void invalidDimensionIds(String id) {
        assertFalse(Protocol.isDimensionId(id));
    }

    @Test
    void nullAndOverlongDimensionIdsAreInvalid() {
        assertFalse(Protocol.isDimensionId(null));
        assertFalse(Protocol.isDimensionId("a:" + "b".repeat(Protocol.MAX_DIMENSION_ID_LENGTH)));
        assertTrue(Protocol.isDimensionId("a:" + "b".repeat(Protocol.MAX_DIMENSION_ID_LENGTH - 2)));
    }

    @Test
    void fieldRatesAndRadii() {
        assertTrue(Protocol.isFieldRate(1));
        assertTrue(Protocol.isFieldRate(2048));
        assertFalse(Protocol.isFieldRate(4));
        assertFalse(Protocol.isFieldRate(0));
        assertFalse(Protocol.isFieldRate(2049));
        assertTrue(Protocol.isRadius(1));
        assertTrue(Protocol.isRadius(32));
        assertFalse(Protocol.isRadius(0));
        assertFalse(Protocol.isRadius(33));
        assertFalse(Protocol.isRadius(1024));
    }
}
