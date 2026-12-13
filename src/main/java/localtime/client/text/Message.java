package localtime.client.text;

import java.util.List;
import java.util.Objects;

/**
 * A player-visible text as a translation key and its arguments, already formatted as strings. Pure, so the control
 * and HUD logic can be tested on a plain JVM; the client turns it into a translatable component.
 *
 * @param key  the translation key in {@code assets/localtime/lang/en_us.json}
 * @param args the arguments for the key's {@code %s} / {@code %1$s} placeholders, in order; immutable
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
