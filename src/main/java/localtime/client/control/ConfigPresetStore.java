package localtime.client.control;

import java.util.OptionalInt;
import localtime.LocalTime;
import localtime.config.ClientConfig;
import localtime.rate.Rates;

/**
 * The selected preset kept in the client config ({@code selectedPreset} in {@code localtime-client.toml}), so it is
 * remembered between sessions (Local-Time.md, page 2, "Lifetime": "Remember the selected preset locally"). Client
 * only; call from the client main thread.
 */
public final class ConfigPresetStore implements FieldControls.PresetStore {
    /** 4x, the design's starting preset, used if the config cannot be read. */
    static final int DEFAULT_QUARTERS = 16;

    @Override
    public int selectedQuarters() {
        try {
            Number value = ClientConfig.SELECTED_PRESET.get();
            OptionalInt q = Rates.toQuarters(value.doubleValue());
            if (q.isPresent() && Rates.isValidPresetRate(value.doubleValue())) {
                return q.getAsInt();
            }
        } catch (IllegalStateException e) {
            LocalTime.LOGGER.warn("Local Time: client config not loaded, using the 4x preset", e);
        }
        return DEFAULT_QUARTERS;
    }

    @Override
    public void setSelectedQuarters(int quarters) {
        try {
            ClientConfig.SELECTED_PRESET.set(Rates.toRate(quarters));
            ClientConfig.SELECTED_PRESET.save();
        } catch (IllegalStateException | NullPointerException e) {
            LocalTime.LOGGER.warn("Local Time: could not save the selected preset", e);
        }
    }
}
