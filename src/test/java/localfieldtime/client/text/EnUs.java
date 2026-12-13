package localfieldtime.client.text;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test helper: reads {@code assets/localfieldtime/lang/en_us.json} (a flat object of strings) and renders a
 * {@link Message} the way vanilla's {@code TranslatableContents} does for string arguments: {@code %s} takes the next
 * argument, {@code %n$s} the n-th, {@code %%} is a percent sign.
 */
public final class EnUs {
    private static final Pattern ENTRY = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern FORMAT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");
    private static final Map<String, String> ENTRIES = load();

    private EnUs() {
    }

    public static Map<String, String> entries() {
        return ENTRIES;
    }

    public static String render(Message message) {
        String pattern = ENTRIES.get(message.key());
        if (pattern == null) {
            throw new AssertionError("missing translation: " + message.key());
        }
        StringBuilder out = new StringBuilder();
        Matcher m = FORMAT.matcher(pattern);
        int next = 0;
        int last = 0;
        while (m.find()) {
            out.append(pattern, last, m.start());
            last = m.end();
            String type = m.group(2);
            if ("%".equals(type)) {
                out.append('%');
                continue;
            }
            if (!"s".equals(type)) {
                throw new AssertionError("unsupported format in " + message.key() + ": " + m.group());
            }
            int index = m.group(1) != null ? Integer.parseInt(m.group(1)) - 1 : next++;
            out.append(message.args().get(index));
        }
        out.append(pattern.substring(last));
        return out.toString();
    }

    private static Map<String, String> load() {
        String json;
        try (InputStream in = EnUs.class.getResourceAsStream("/assets/localfieldtime/lang/en_us.json")) {
            json = in != null ? new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    : Files.readString(Path.of("src/main/resources/assets/localfieldtime/lang/en_us.json"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        Map<String, String> map = new LinkedHashMap<>();
        Matcher m = ENTRY.matcher(json);
        while (m.find()) {
            if (map.put(unescape(m.group(1)), unescape(m.group(2))) != null) {
                throw new IllegalStateException("duplicate key " + m.group(1));
            }
        }
        return map;
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char e = s.charAt(++i);
            switch (e) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'u' -> {
                    out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> out.append(e);
            }
        }
        return out.toString();
    }
}
