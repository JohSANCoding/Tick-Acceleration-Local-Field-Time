package localfieldtime.config;

import localfieldtime.rate.Rates;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Presentation settings (NeoForge CLIENT config, config/localfieldtime-client.toml). */
public final class ClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue SHOW_HUD = BUILDER
            .comment("Show the field status (for example \"FAST 4x - 8 m\") above the hotbar. Default: true.")
            .define("showHud", true);

    public static final ModConfigSpec.BooleanValue PERSISTENT_OUTLINE = BUILDER
            .comment("Keep the wireframe ring marking the field radius visible while the field is active,",
                    "instead of showing it briefly on change. Default: false.")
            .define("persistentOutline", false);

    public static final ModConfigSpec.ConfigValue<Number> SELECTED_PRESET = BUILDER
            .comment("The preset selected with the cycle key, remembered between sessions.",
                    "Must be a positive multiple of 0.25, at most 512.0, and not 1.0. The server decides",
                    "whether it is usable. Default: 4.0.")
            .define("selectedPreset", (Number) 4.0, ClientConfig::isPresetValue);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientConfig() {
    }

    private static boolean isPresetValue(Object value) {
        return value instanceof Number n && Rates.isValidPresetRate(n.doubleValue());
    }
}
