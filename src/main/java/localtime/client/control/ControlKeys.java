package localtime.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/**
 * The two key mappings (G toggle, V cycle) in their own "Local Time" category, and their polling. Client only.
 *
 * <p>Registered in {@link RegisterKeyMappingsEvent} (mod bus). Polled from {@code ClientTickEvent.Post} (game bus),
 * which {@code Minecraft.tick} fires once per ordinary client tick: the polling does not depend on the local player's
 * own simulation speed.
 */
public final class ControlKeys {
    public static final String CATEGORY = "key.categories.localtime";

    static final KeyMapping TOGGLE = new KeyMapping("key.localtime.toggle", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_G, CATEGORY);
    static final KeyMapping CYCLE = new KeyMapping("key.localtime.cycle", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_V, CATEGORY);

    private static final KeyLatch TOGGLE_LATCH = new KeyLatch();
    private static final KeyLatch CYCLE_LATCH = new KeyLatch();

    private ControlKeys() {
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(CYCLE);
    }

    /**
     * Once per client tick. Drains both keys' clicks every tick; acts only when there is a player and a level and no
     * screen or loading overlay is open, and only on a press that follows a release.
     */
    public static void tick(Minecraft mc, FieldControls controls) {
        int toggleClicks = drain(TOGGLE);
        int cycleClicks = drain(CYCLE);
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) {
            TOGGLE_LATCH.suppress();
            CYCLE_LATCH.suppress();
            return;
        }
        if (TOGGLE_LATCH.poll(toggleClicks, TOGGLE.isDown())) {
            controls.toggle();
        }
        if (CYCLE_LATCH.poll(cycleClicks, CYCLE.isDown())) {
            controls.cycle();
        }
    }

    private static int drain(KeyMapping key) {
        int n = 0;
        while (key.consumeClick()) {
            n++;
        }
        return n;
    }
}
