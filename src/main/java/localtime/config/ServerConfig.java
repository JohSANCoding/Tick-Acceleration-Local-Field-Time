package localtime.config;

import java.util.List;
import java.util.OptionalInt;
import localtime.rate.Rates;
import localtime.rate.UsableRates;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server policy (NeoForge SERVER config). Defaults follow Local-Time.md, page 2, "Proposed server defaults".
 *
 * <p>The file is {@code config/localtime-server.toml} in the game directory, and a copy placed in a world's
 * {@code serverconfig/} folder overrides it for that world. A GameTest or dev run generates the defaults at
 * {@code run/config/localtime-server.toml}.
 *
 * <p>Rate values are read as {@link Number} because TOML may store {@code 2} as an integer and {@code 2.0}
 * as a float; both are accepted when they are exact multiples of 0.25. {@code radius} and
 * {@code maxFieldsPerDimension} are also read as {@link Number} so that a fractional value such as {@code 8.9} is
 * rejected by validation (NeoForge then restores the default and logs the correction) instead of being truncated.
 *
 * <p>The list of usable rates (DECISIONS.md, D9 to D11) is rebuilt whenever this config loads or reloads, and
 * emptied when it unloads.
 */
public final class ServerConfig {
    public static final int MIN_RADIUS = 1;
    public static final int MAX_RADIUS = 32;
    public static final int DEFAULT_RADIUS = 8;
    public static final int DEFAULT_MAX_FIELDS_PER_DIMENSION = 4;
    /** Unit W5a, rule O3: the overload budget in milliseconds per tick; 0 turns the protection off. */
    public static final int MIN_OVERLOAD_BUDGET_MS = 0;
    public static final int MAX_OVERLOAD_BUDGET_MS = 1000;
    public static final int DEFAULT_OVERLOAD_BUDGET_MS = 30;

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.ConfigValue<Number> RADIUS = BUILDER
            .comment("Field radius in blocks. The field is a sphere centred on the owner's feet.",
                    "Whole number from 1 to 32. Default: 8.")
            .define("radius", (Number) DEFAULT_RADIUS, ServerConfig::isRadiusValue);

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

    public static final ModConfigSpec.ConfigValue<Number> MAX_FIELDS_PER_DIMENSION = BUILDER
            .comment("Maximum number of fields active at the same time in one dimension.",
                    "Further activations are rejected. Whole number, at least 1. Default: 4.")
            .define("maxFieldsPerDimension", (Number) DEFAULT_MAX_FIELDS_PER_DIMENSION,
                    ServerConfig::isMaxFieldsValue);

    public static final ModConfigSpec.BooleanValue REQUIRE_OPERATOR = BUILDER
            .comment("If true, only the single-player world owner or a server operator may activate a field.",
                    "\"Operator\" means what vanilla Minecraft means by it (PlayerList.isOp): a player in the ops",
                    "list, the single-player owner when cheats are on, and EVERY player on a world opened to LAN",
                    "with cheats (\"Allow Commands\") enabled, because vanilla gives them all operator rights.",
                    "Everyone inside an active field is affected, including other players. Default: true.")
            .define("requireOperator", true);

    public static final ModConfigSpec.ConfigValue<Number> OVERLOAD_BUDGET_MS = BUILDER
            .comment("Overload protection. If the extra steps of the fields in one dimension take more than this",
                    "many milliseconds per server tick on average over 40 ticks (2 seconds), every field in that",
                    "dimension is switched off and their owners are told. 0 turns the protection off.",
                    "Whole number from 0 to 1000. Default: 30.")
            .define("overloadBudgetMs", (Number) DEFAULT_OVERLOAD_BUDGET_MS, ServerConfig::isOverloadBudgetValue);

    /** Unit W7a, rule I1: whether a player's Iron's Spells magic advances per living step in a level with a field. */
    public static final ModConfigSpec.BooleanValue IRONS_SPELLS_FOLLOW_FIELD = BUILDER
            .comment("Has no effect unless Iron's Spells 'n Spellbooks is installed.",
                    "When true, a player's cast time, spell cooldowns, recast windows and mana regeneration",
                    "follow the field the player is in (faster in a fast field, slower in a slow one), like",
                    "everything else about the player. When false they run at normal world speed. Default: true.")
            .define("ironsSpellsFollowField", true);

    public static final ModConfigSpec SPEC = BUILDER.build();

    /** Usable rates in quarter-steps; empty until the config has loaded. Replaced, never mutated. */
    private static volatile List<Integer> usableRates = List.of();

    private ServerConfig() {
    }

    /** Field radius in blocks (1 to 32). */
    public static int radius() {
        return RADIUS.get().intValue(); // exact: validation admits only whole numbers in range
    }

    /** Maximum number of simultaneous fields per dimension (at least 1). */
    public static int maxFieldsPerDimension() {
        return MAX_FIELDS_PER_DIMENSION.get().intValue(); // exact: validation admits only whole numbers in range
    }

    /** Unit W5a, rule O3: the overload budget in milliseconds per tick (0 to 1000; 0 = protection off). */
    public static int overloadBudgetMs() {
        return OVERLOAD_BUDGET_MS.get().intValue(); // exact: validation admits only whole numbers in range
    }

    /** The configured maximum rate in quarter-steps. */
    private static int maxRateQuarters() {
        OptionalInt q = Rates.toQuarters(MAX_RATE.get().doubleValue());
        return q.orElse(Rates.STANDARD_LIMIT); // unreachable after validation; 8x is the safe fallback
    }

    /**
     * The usable rates in quarter-steps, in configured order, deduplicated (D10). Immutable; may be empty (D11).
     * Empty before the server config has loaded and after it unloads.
     */
    public static List<Integer> usableRates() {
        return usableRates;
    }

    /**
     * Whether a rate (in quarter-steps) may be activated: it must be in {@link #usableRates()}, which already
     * applies every rule of D9. Does not allocate.
     */
    public static boolean isAllowed(int quarters) {
        return UsableRates.contains(usableRates, quarters);
    }

    /** Mod-bus listener for {@link ModConfigEvent.Loading}, {@link ModConfigEvent.Reloading} and Unloading. */
    public static void onConfigEvent(ModConfigEvent event) {
        ModConfig config = event.getConfig();
        if (config.getSpec() != SPEC) {
            return;
        }
        if (event instanceof ModConfigEvent.Unloading) {
            usableRates = List.of();
        } else {
            rebuildUsableRates();
        }
    }

    private static void rebuildUsableRates() {
        usableRates = UsableRates.compute(PRESETS.get(), maxRateQuarters(), EXPERIMENTAL_RATES.get());
    }

    private static boolean isRadiusValue(Object value) {
        return ConfigChecks.isWholeInRange(value, MIN_RADIUS, MAX_RADIUS);
    }

    private static boolean isMaxFieldsValue(Object value) {
        return ConfigChecks.isWholeInRange(value, 1, Integer.MAX_VALUE);
    }

    private static boolean isOverloadBudgetValue(Object value) {
        return ConfigChecks.isWholeInRange(value, MIN_OVERLOAD_BUDGET_MS, MAX_OVERLOAD_BUDGET_MS);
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
