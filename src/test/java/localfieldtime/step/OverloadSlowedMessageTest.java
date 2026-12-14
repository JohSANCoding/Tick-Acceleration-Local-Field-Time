package localfieldtime.step;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import localfieldtime.client.text.EnUs;
import localfieldtime.client.text.Message;
import org.junit.jupiter.api.Test;

/** The message telling an owner overload protection slowed its field. */
class OverloadSlowedMessageTest {
    @Test
    void fallbackMatchesTheEnglishLangEntry() {
        assertEquals(OverloadGuard.SLOWED_MESSAGE_FALLBACK, EnUs.entries().get(OverloadGuard.SLOWED_MESSAGE_KEY));
        String text = EnUs.render(new Message(OverloadGuard.SLOWED_MESSAGE_KEY, List.of("41.3", "30", "4x")));
        assertEquals("Local Field Time: your field was slowed to 4x. The fields' extra steps took 41.3 ms per tick"
                + " on average (limit 30 ms).", text);
    }
}
