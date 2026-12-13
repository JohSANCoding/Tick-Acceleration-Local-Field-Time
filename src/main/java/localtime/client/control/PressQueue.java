package localtime.client.control;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Turns the input events of the two key mappings into an ordered list of actions, one per gameplay press, and hands
 * them out on the next client tick (Local-Time.md, page 2: "A held key never repeats", "Ignore repeats until release
 * and suppress gameplay input in menus"). Pure.
 *
 * <p><b>Why decide at the input event.</b> In 1.21.1 {@code KeyboardHandler.keyPress} calls {@code KeyMapping.click}
 * for GLFW PRESS and REPEAT alike, and only when no screen is open and the key was not taken by an F3 debug chord;
 * {@code MouseHandler.onPress} clicks only on a press with no screen or overlay open. NeoForge then fires
 * {@code InputEvent.Key} or {@code InputEvent.MouseButton.Post} for the same physical event, with its GLFW action.
 * So the clicks taken from a mapping in that event handler are exactly the clicks of that one physical event, and the
 * action says whether it was a press or a repeat. Sampling once per tick instead loses a release and a new press
 * that both fall between two ticks, and cannot tell the order of two keys pressed within one tick.
 *
 * <p><b>Rule.</b> For each input event and mapping ({@link #onInput}): a PRESS for which vanilla added at least one
 * click is one action, appended to the queue; a REPEAT, a RELEASE, or a PRESS without a click (a menu was open, or
 * the key was part of a debug chord) is none. At most {@link #CAPACITY} actions wait; further presses before the next
 * tick are dropped.
 *
 * <p><b>Dispatch.</b> Once per dispatch ({@link #tick}; since unit W3b called once per rendered frame, not per client
 * tick): if gameplay input does not apply now (no player or level, a screen or overlay open) the queue is cleared;
 * otherwise the actions are handed out in the order pressed.
 */
public final class PressQueue {
    /** What a press of a mapping asks for. */
    public enum Action { TOGGLE, CYCLE }

    /** Receives the queued actions, in order. */
    @FunctionalInterface
    public interface Handler {
        void run(Action action);
    }

    /** GLFW_RELEASE, GLFW_PRESS and GLFW_REPEAT, as carried by NeoForge's input events. */
    public static final int RELEASE = 0;
    public static final int PRESS = 1;
    public static final int REPEAT = 2;

    /** The most actions kept between two client ticks; one tick is 50 ms at normal speed. */
    public static final int CAPACITY = 16;

    private final ArrayDeque<Action> queue = new ArrayDeque<>(CAPACITY);

    /**
     * One input event as it affected one mapping.
     *
     * @param action     the mapping's action
     * @param glfwAction the event's GLFW action ({@link #RELEASE}, {@link #PRESS} or {@link #REPEAT})
     * @param clicks     the clicks vanilla added to the mapping for this event, taken with {@code consumeClick}
     * @return true if an action was queued
     */
    public boolean onInput(Action action, int glfwAction, int clicks) {
        Objects.requireNonNull(action, "action");
        if (glfwAction != PRESS || clicks <= 0 || queue.size() >= CAPACITY) {
            return false;
        }
        queue.addLast(action);
        return true;
    }

    /**
     * Once per client tick. Hands the queued actions to {@code handler} in order if {@code gameplayInput}, otherwise
     * drops them; the queue is empty afterwards either way.
     */
    public void tick(boolean gameplayInput, Handler handler) {
        Objects.requireNonNull(handler, "handler");
        if (!gameplayInput) {
            queue.clear();
            return;
        }
        Action next;
        while ((next = queue.pollFirst()) != null) {
            handler.run(next);
        }
    }

    /** Drops all queued actions (login, logout). */
    public void clear() {
        queue.clear();
    }

    /** The number of actions waiting for the next tick. */
    public int size() {
        return queue.size();
    }
}
