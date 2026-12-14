package localfieldtime.client.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** Every key the client code uses has an English text, and the file holds no others. */
class LangFileTest {
    /** Every key of ServerConfig and ClientConfig, as written in the config files. */
    private static final Set<String> CONFIG_KEYS = Set.of(
            "radius", "presets", "maxRate", "experimentalRates", "maxFieldsPerDimension", "requireOperator",
            "overloadBudgetMs", "ironsSpellsFollowField", "showHud", "ringMode", "selectedPreset");

    @Test
    void theConfigClassesDefineExactlyTheLabelledKeys() throws java.io.IOException {
        // Read from the sources: the unit-test classpath has no NeoForge, so the built specs cannot be loaded here.
        // Any builder call starting with "define" counts, with the key on the same or a following line.
        Set<String> defined = new TreeSet<>();
        java.util.regex.Pattern define = java.util.regex.Pattern.compile("\\.define\\w*\\(\\s*\"([^\"]+)\"");
        int calls = 0;
        for (String file : new String[] {"ServerConfig.java", "ClientConfig.java"}) {
            String source = java.nio.file.Files.readString(
                    java.nio.file.Path.of("src", "main", "java", "localfieldtime", "config", file));
            java.util.regex.Matcher m = define.matcher(source);
            while (m.find()) {
                defined.add(m.group(1));
            }
            java.util.regex.Matcher any = java.util.regex.Pattern.compile("\\.define\\w*\\(").matcher(source);
            while (any.find()) {
                calls++;
            }
        }
        assertEquals(new TreeSet<>(CONFIG_KEYS), defined, "a config value without a label shows its raw key on the screen");
        assertEquals(CONFIG_KEYS.size(), calls, "every define call must give its key as a string literal");
    }

    @Test
    void enUsHasExactlyTheKeysTheClientUses() {
        Set<String> expected = new TreeSet<>(Set.of(
                // ControlKeys
                "key.category.localfieldtime.controls", "key.localfieldtime.toggle", "key.localfieldtime.cycle",
                "key.localfieldtime.cycle_back",
                // HudLine
                "localfieldtime.hud.own.fast", "localfieldtime.hud.own.slow",
                "localfieldtime.hud.other.fast", "localfieldtime.hud.other.slow",
                "localfieldtime.hud.overridden.fast", "localfieldtime.hud.overridden.slow",
                // FieldControls
                "localfieldtime.message.selected.fast", "localfieldtime.message.selected.slow",
                "localfieldtime.message.no_rates", "localfieldtime.message.not_usable",
                "localfieldtime.message.unavailable",
                "localfieldtime.rejected.not_authorised", "localfieldtime.rejected.rate_not_usable",
                "localfieldtime.rejected.dimension_full", "localfieldtime.rejected.stale",
                "localfieldtime.rejected.not_alive",
                // Sent by the server (FieldManager, OverloadGuard.MESSAGE_KEY), translated by the client
                "localfieldtime.overload.switched_off", "localfieldtime.overload.slowed",
                // ConfigScreens: the built-in config screen's title and the two file sections
                "localfieldtime.configuration.title",
                "localfieldtime.configuration.section.localfieldtime.server.toml",
                "localfieldtime.configuration.section.localfieldtime.server.toml.title",
                "localfieldtime.configuration.section.localfieldtime.client.toml",
                "localfieldtime.configuration.section.localfieldtime.client.toml.title"));
        // ConfigScreens: one label per config value, "localfieldtime.configuration.<key>", the key as in the file
        for (String key : CONFIG_KEYS) {
            expected.add("localfieldtime.configuration." + key);
        }
        assertEquals(expected, new TreeSet<>(EnUs.entries().keySet()));
        assertEquals("Local Field Time", EnUs.entries().get("key.category.localfieldtime.controls"));
    }
}
