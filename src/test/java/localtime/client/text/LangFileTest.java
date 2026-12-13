package localtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** Every key the client code uses has an English text, and the file holds no others. */
class LangFileTest {
    @Test
    void enUsHasExactlyTheKeysTheClientUses() {
        Set<String> expected = new TreeSet<>(Set.of(
                // ControlKeys
                "key.categories.localtime", "key.localtime.toggle", "key.localtime.cycle",
                // HudLine
                "localtime.hud.own.fast", "localtime.hud.own.slow",
                "localtime.hud.other.fast", "localtime.hud.other.slow",
                "localtime.hud.overridden.fast", "localtime.hud.overridden.slow",
                // FieldControls
                "localtime.message.selected.fast", "localtime.message.selected.slow",
                "localtime.message.no_rates", "localtime.message.not_usable", "localtime.message.unavailable",
                "localtime.rejected.not_authorised", "localtime.rejected.rate_not_usable",
                "localtime.rejected.dimension_full", "localtime.rejected.stale",
                "localtime.rejected.not_alive",
                // W5a: sent by the server (FieldManager, OverloadGuard.MESSAGE_KEY), translated by the client
                "localtime.overload.switched_off"));
        assertEquals(expected, new TreeSet<>(EnUs.entries().keySet()));
        assertEquals("Local Time", EnUs.entries().get("key.categories.localtime"));
    }
}
