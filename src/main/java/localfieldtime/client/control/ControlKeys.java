package localfieldtime.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import localfieldtime.LocalFieldTime;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/**
 * The key mappings (G toggle, V cycle, Shift+V or the unbound previous-preset key back) and their input handling.
 * Each press is taken at its input event, right after vanilla has counted the mapping's clicks, queued in a
 * {@link PressQueue}, and run once per frame, so it does not wait for a slow client tick (5 a second at 1/4x). Going
 * through the mappings follows rebinding, mouse bindings, menus and debug chords as vanilla decides them.
 */
public final class ControlKeys {
    /** The mappings' category; its label is the lang key {@code key.category.localfieldtime.controls}. */
    public static final KeyMapping.Category CATEGORY =
            new KeyMapping.Category(Identifier.fromNamespaceAndPath(LocalFieldTime.MODID, "controls"));

    static final KeyMapping TOGGLE = new KeyMapping("key.localfieldtime.toggle", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_G, CATEGORY);
    static final KeyMapping CYCLE = new KeyMapping("key.localfieldtime.cycle", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_V, CATEGORY);
    static final KeyMapping CYCLE_BACK = new KeyMapping("key.localfieldtime.cycle_back", KeyConflictContext.IN_GAME,
            InputConstants.UNKNOWN, CATEGORY);

    private static final PressQueue QUEUE = new PressQueue();

    private ControlKeys() {
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        event.register(TOGGLE);
        event.register(CYCLE);
        event.register(CYCLE_BACK);
    }

    /** A keyboard key was pressed, repeated or released; vanilla has already handled it. */
    public static void onKeyInput(InputEvent.Key event) {
        take(event.getAction(), event.getKeyEvent().modifiers());
    }

    /** A mouse button was pressed or released; vanilla has already handled it. */
    public static void onMouseButton(InputEvent.MouseButton.Post event) {
        take(event.getAction(), event.getMouseButtonInfo().modifiers());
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
                case CYCLE_BACK -> controls.cycleBack();
            }
        });
        drain(TOGGLE);
        drain(CYCLE);
        drain(CYCLE_BACK);
    }

    /** Drops queued presses (login, logout). */
    public static void reset() {
        QUEUE.clear();
    }

    /**
     * Takes the clicks this input event added to each mapping and queues at most one action per mapping; Shift in
     * the event's own modifiers makes the cycle go backwards. The previous-preset mapping goes backwards always.
     */
    private static void take(int glfwAction, int glfwModifiers) {
        QUEUE.onInput(PressQueue.Action.TOGGLE, glfwAction, drain(TOGGLE));
        QUEUE.onInput(PressQueue.cycleAction(glfwModifiers), glfwAction, drain(CYCLE));
        QUEUE.onInput(PressQueue.Action.CYCLE_BACK, glfwAction, drain(CYCLE_BACK));
    }

    private static int drain(KeyMapping key) {
        int n = 0;
        while (key.consumeClick()) {
            n++;
        }
        return n;
    }
}
