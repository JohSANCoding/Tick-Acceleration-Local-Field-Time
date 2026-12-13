package localtime.client;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The "Config" button of the mod list: NeoForge's built-in editor over {@code localtime-server.toml} and
 * {@code localtime-client.toml}. Nothing is stored here; the editor writes the same values the files hold, saves the
 * file when its screen closes, and NeoForge then fires the reload event the mod already listens to.
 *
 * <p>The server file can be edited only while its world is loaded and not shared (NeoForge greys the button out at the
 * title screen, on a remote server, and on a world opened to LAN).
 *
 * <p>Labels come from {@code localtime.configuration.<key>} in the language file; the tooltips fall back to the
 * comments in the config classes.
 */
final class ConfigScreens {
    private ConfigScreens() {
    }

    static void register(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (mod, parent) -> new ConfigurationScreen(mod, parent, NumberSection::new));
    }

    /**
     * The mod's numbers are declared as {@link Number} so that the file may say {@code 8} or {@code 8.0}
     * (see {@code ServerConfig}). The built-in screen casts the stored value to the type of the default, which would
     * throw for a hand-edited {@code maxRate = 16}. This section reads the stored number through {@link Number}
     * instead; everything else is the built-in behaviour, including validation by the config's own checks.
     */
    static final class NumberSection extends ConfigurationScreen.ConfigurationSectionScreen {
        NumberSection(Screen parent, ModConfig.Type type, ModConfig modConfig, Component title) {
            super(parent, type, modConfig, title);
        }

        @Override
        protected Element createIntegerValue(String key, ModConfigSpec.ValueSpec spec, Supplier<Integer> source,
                Consumer<Integer> target) {
            return super.createIntegerValue(key, spec, () -> stored(key, 0).intValue(), target);
        }

        @Override
        protected Element createDoubleValue(String key, ModConfigSpec.ValueSpec spec, Supplier<Double> source,
                Consumer<Double> target) {
            return super.createDoubleValue(key, spec, () -> stored(key, 0.0).doubleValue(), target);
        }

        /**
         * Puts {@link NumberList} where the built-in button looks for its list screen (the section's cache, by key),
         * so the button, its label and its tooltip stay the built-in ones.
         */
        @Override
        protected <T> Element createList(String key, ModConfigSpec.ListValueSpec spec,
                ModConfigSpec.ConfigValue<List<T>> list) {
            sectionCache.computeIfAbsent(key, k -> new NumberList<>(Context.list(context, this), key,
                    Component.translatable(CRUMB_KEY, getTitle(), ConfigurationScreen.CRUMB_SEPARATOR,
                            getTranslationComponent(key)),
                    spec, list));
            return super.createList(key, spec, list);
        }

        /** The number stored under a key of this section, whatever numeric type the file gave it. */
        private Number stored(String key, Number fallback) {
            for (UnmodifiableConfig.Entry entry : context.entries()) {
                if (entry.getKey().equals(key) && entry.getRawValue() instanceof ModConfigSpec.ConfigValue<?> value
                        && value.getRaw() instanceof Number number) {
                    return number;
                }
            }
            return fallback;
        }
    }

    /** NeoForge's own key for a list screen's title ("parent > child"); private there, so repeated here. */
    private static final String CRUMB_KEY = "neoforge.configuration.uitext.breadcrumb.order";

    /**
     * The preset list. The built-in rows compare each typed value with the value the row had when it was drawn, so
     * typing 4, then 6, then 4 again left 6 in the list while the box showed 4 (GPT, W6c round 1). These rows compare
     * with the list's current value. Every number is edited as a decimal, so a row the file wrote as {@code 2} can
     * become {@code 2.5}; the config's own check still decides what is valid.
     */
    static final class NumberList<E> extends ConfigurationScreen.ConfigurationListScreen<E> {
        NumberList(Context context, String key, Component title, ModConfigSpec.ListValueSpec spec,
                ModConfigSpec.ConfigValue<List<E>> list) {
            super(context, key, title, spec, list);
        }

        @Override
        protected Element createDoubleListValue(int idx, Double value) {
            return numberRow(idx);
        }

        @Override
        protected Element createIntegerListValue(int idx, Integer value) {
            return numberRow(idx);
        }

        @Override
        protected Element createLongListValue(int idx, Long value) {
            return numberRow(idx);
        }

        @SuppressWarnings("unchecked")
        private Element numberRow(int idx) {
            return createNumberBox(key, spec, () -> ((Number) cfgList.get(idx)).doubleValue(),
                    v -> cfgList.set(idx, (E) v), v -> spec.test(List.of(v)), Double::parseDouble, 0.0);
        }
    }
}
