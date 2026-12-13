package localtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** Every key the client code uses has an English text, and the file holds no others. */
class LangFileTest {
    /** Every key of ServerConfig and ClientConfig, as written in the config files. */
    private static final Set<String> CONFIG_KEYS = Set.of(
            "radius", "presets", "maxRate", "experimentalRates", "maxFieldsPerDimension", "requireOperator",
            "overloadBudgetMs", "showHud", "persistentOutline", "selectedPreset");

    @Test
    void theConfigClassesDefineExactlyTheLabelledKeys() throws java.io.IOException {
        Set<String> defined = new TreeSet<>();
        java.util.regex.Pattern define = java.util.regex.Pattern.compile("\\.define(?:List|InRange)?\\(\"([A-Za-z]+)\"");
        for (String file : new String[] {"ServerConfig.java", "ClientConfig.java"}) {
            String source = java.nio.file.Files.readString(
                    java.nio.file.Path.of("src", "main", "java", "localtime", "config", file));
            java.util.regex.Matcher m = define.matcher(source);
            while (m.find()) {
                defined.add(m.group(1));
            }
        }
        assertEquals(new TreeSet<>(CONFIG_KEYS), defined, "a config value without a label shows its raw key on the screen");
    }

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
                "localtime.overload.switched_off",
                // ConfigScreens: the built-in config screen's title and the two file sections
                "localtime.configuration.title",
                "localtime.configuration.section.localtime.server.toml",
                "localtime.configuration.section.localtime.server.toml.title",
                "localtime.configuration.section.localtime.client.toml",
                "localtime.configuration.section.localtime.client.toml.title"));
        // ConfigScreens: one label per config value, "localtime.configuration.<key>" with the key as the file has it
        for (String key : CONFIG_KEYS) {
            expected.add("localtime.configuration." + key);
        }
        assertEquals(expected, new TreeSet<>(EnUs.entries().keySet()));
        assertEquals("Local Time", EnUs.entries().get("key.categories.localtime"));
    }
}
