package localfieldtime.client.text;

import java.util.List;
import java.util.Objects;

/**
 * A player-visible text as a translation key and its arguments, already formatted as strings. Pure, so the control
 * and HUD logic is unit-tested; the client turns it into a translatable component.
 */
public record Message(String key, List<String> args) {
    public Message {
        Objects.requireNonNull(key, "key");
        args = List.copyOf(args);
    }

    public static Message of(String key, String... args) {
        return new Message(key, List.of(args));
    }
}
