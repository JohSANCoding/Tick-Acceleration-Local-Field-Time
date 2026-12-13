package localtime.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/**
 * The two key mappings (G toggle, V cycle) in their own "Local Time" category, and their input handling. Client only.
 *
 * <p>Registered in {@link RegisterKeyMappingsEvent} (mod bus). Each press is decided at its input event
 * ({@link InputEvent.Key} and {@link InputEvent.MouseButton.Post}, game bus, fired on the client main thread right
 * after vanilla has added the mapping's clicks for that physical event) and queued in a {@link PressQueue}; the queue
 * is dispatched from {@code RenderFrameEvent.Pre} (game bus), which {@code Minecraft.runTick} fires once per rendered
 * frame, so the dispatch does not depend on the client's tick length, which follows the local player's clock (unit
 * W3b: 5 ticks a second at 1/4x). Going through the mappings follows rebinding, mouse bindings, menus and debug chords
 * as vanilla decides them.
 */
public final class ControlKeys {
    public static final String CATEGORY = "key.categories.localtime";

    static final KeyMapping TOGGLE = new KeyMapping("key.localtime.toggle", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_G, CATEGORY);
    static final KeyMapping CYCLE = new KeyMapping("key.localtime.cycle", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_V, CATEGORY);

    private static final PressQueue QUEUE = new PressQueue();

    private ControlKeys() {
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(CYCLE);
    }

    /** A keyboard key was pressed, repeated or released; vanilla has already handled it. */
    public static void onKeyInput(InputEvent.Key event) {
        take(event.getAction());
    }

    /** A mouse button was pressed or released; vanilla has already handled it. */
    public static void onMouseButton(InputEvent.MouseButton.Post event) {
        take(event.getAction());
    }

    /**
     * Once per frame: runs the presses queued since the last call, in order, if there is a player and a level and
     * no screen or loading overlay is open; otherwise drops them. Then drains any clicks not taken at an input event,
     * without acting on them.
     */
    public static void tick(Minecraft mc, FieldControls controls) {
        boolean gameplayInput = mc.player != null && mc.level != null && mc.screen == null && mc.getOverlay() == null;
        QUEUE.tick(gameplayInput, action -> {
            switch (action) {
                case TOGGLE -> controls.toggle();
                case CYCLE -> controls.cycle();
            }
        });
        drain(TOGGLE);
        drain(CYCLE);
    }

    /** Drops queued presses (login, logout). */
    public static void reset() {
        QUEUE.clear();
    }

    /** Takes the clicks this input event added to each mapping and queues at most one action per mapping. */
    private static void take(int glfwAction) {
        QUEUE.onInput(PressQueue.Action.TOGGLE, glfwAction, drain(TOGGLE));
        QUEUE.onInput(PressQueue.Action.CYCLE, glfwAction, drain(CYCLE));
    }

    private static int drain(KeyMapping key) {
        int n = 0;
        while (key.consumeClick()) {
            n++;
        }
        return n;
    }
}
