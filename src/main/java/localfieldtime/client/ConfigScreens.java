package localfieldtime.client;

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
 * The mod list's "Config" button: NeoForge's built-in editor over the server and client config files, which saves on
 * close and fires the reload event the mod already listens to. The server file is editable only while its world is
 * loaded and not shared. Labels come from {@code localfieldtime.configuration.<key>} in the language file.
 */
final class ConfigScreens {
    private ConfigScreens() {
    }

    static void register(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (mod, parent) -> new ConfigurationScreen(mod, parent, NumberSection::new));
    }

    /**
     * Reads stored values through {@link Number}: the file may say {@code 8} or {@code 8.0}, and the built-in screen's
     * cast to the default's type would throw for a hand-edited {@code maxRate = 16}.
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
     * The preset list. Its rows compare a typed value with the list's current value; the built-in rows compare with the
     * value when drawn, so typing 4, 6, 4 would leave 6 in the list. Every number is edited as a decimal.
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
