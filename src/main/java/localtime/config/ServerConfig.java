package localtime.config;

import java.util.List;
import java.util.OptionalInt;
import localtime.rate.Rates;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server policy (NeoForge SERVER config, stored per world in serverconfig/localtime-server.toml).
 * Defaults follow Local-Time.md, page 2, "Proposed server defaults".
 *
 * <p>Rate values are read as {@link Number} because TOML may store {@code 2} as an integer and {@code 2.0}
 * as a float; both are accepted when they are exact multiples of 0.25.
 */
public final class ServerConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.IntValue RADIUS = BUILDER
            .comment("Field radius in blocks. The field is a sphere centred on the owner's feet.")
            .defineInRange("radius", 8, 1, 32);

    public static final ModConfigSpec.ConfigValue<List<? extends Number>> PRESETS = BUILDER
            .comment("Speed presets a player can cycle through, as multiples of normal speed.",
                    "Each value must be a positive multiple of 0.25, at most 512.0, and must not be 1.0",
                    "(normal speed is \"off\", not a preset). Presets above maxRate, or above 8.0 while",
                    "experimentalRates is false, are not usable.",
                    "Default: [0.25, 0.5, 2.0, 4.0, 8.0].")
            .defineList("presets", List.of(0.25, 0.5, 2.0, 4.0, 8.0), () -> 2.0, ServerConfig::isPresetValue);

    public static final ModConfigSpec.ConfigValue<Number> MAX_RATE = BUILDER
            .comment("Highest rate any field may run at, as a multiple of normal speed.",
                    "Must be a positive multiple of 0.25, at most 512.0. Default: 8.0.",
                    "Rates above 8.0 are honoured only when experimentalRates is also true.")
            .define("maxRate", (Number) 8.0, ServerConfig::isMaxRateValue);

    public static final ModConfigSpec.BooleanValue EXPERIMENTAL_RATES = BUILDER
            .comment("Experimental profile. Rates above 8x (up to maxRate, at most 512x) are honoured only",
                    "when this is true. This is an explicit admin opt-in: extreme rates can drain air and",
                    "health within a single server tick and can overload the server. Default: false.")
            .define("experimentalRates", false);

    public static final ModConfigSpec.IntValue MAX_FIELDS_PER_DIMENSION = BUILDER
            .comment("Maximum number of fields active at the same time in one dimension.",
                    "Further activations are rejected.")
            .defineInRange("maxFieldsPerDimension", 4, 1, Integer.MAX_VALUE);

    public static final ModConfigSpec.BooleanValue REQUIRE_OPERATOR = BUILDER
            .comment("If true, only the single-player world owner or a server operator may activate a field.",
                    "Everyone inside an active field is affected, including other players. Default: true.")
            .define("requireOperator", true);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ServerConfig() {
    }

    /** The configured maximum rate in quarter-steps. */
    public static int maxRateQuarters() {
        OptionalInt q = Rates.toQuarters(MAX_RATE.get().doubleValue());
        return q.orElse(Rates.STANDARD_LIMIT); // unreachable after validation; 8x is the safe fallback
    }

    /** Whether a rate (in quarter-steps) is allowed under the current server settings. */
    public static boolean isAllowed(int quarters) {
        return Rates.isAllowed(quarters, maxRateQuarters(), EXPERIMENTAL_RATES.get());
    }

    private static boolean isPresetValue(Object value) {
        return value instanceof Number n && Rates.isValidPresetRate(n.doubleValue());
    }

    private static boolean isMaxRateValue(Object value) {
        if (!(value instanceof Number n)) {
            return false;
        }
        OptionalInt q = Rates.toQuarters(n.doubleValue());
        return q.isPresent() && q.getAsInt() <= Rates.HARD_LIMIT;
    }
}
