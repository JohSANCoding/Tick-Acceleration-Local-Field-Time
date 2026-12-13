package localfieldtime.client.control;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Turns the input events of the two key mappings into ordered actions, one per gameplay press; a held key never
 * repeats. Pure. In 1.21.1 vanilla clicks a mapping for PRESS and REPEAT alike, only with no screen open and no debug
 * chord, and NeoForge's input event follows with the GLFW action; so a PRESS that added a click is one action.
 * Sampling once per tick would lose a release and press between two ticks and the order of two keys. The cycle
 * direction is taken from the same event's modifier bits.
 */
public final class PressQueue {
    public enum Action { TOGGLE, CYCLE, CYCLE_BACK }

    @FunctionalInterface
    public interface Handler {
        void run(Action action);
    }

    /** GLFW_RELEASE, GLFW_PRESS and GLFW_REPEAT, as carried by NeoForge's input events. */
    public static final int RELEASE = 0;
    public static final int PRESS = 1;
    public static final int REPEAT = 2;

    /** GLFW_MOD_SHIFT, the Shift bit of an input event's modifiers. */
    public static final int MOD_SHIFT = 1;

    /** The most actions kept between two dispatches; further presses are dropped. */
    public static final int CAPACITY = 16;

    private final ArrayDeque<Action> queue = new ArrayDeque<>(CAPACITY);

    /**
     * One input event as it affected one mapping, with the clicks vanilla added for it. A PRESS with a click queues
     * one action; a REPEAT, a RELEASE or a click-less PRESS (menu open, debug chord) queues none.
     */
    public boolean onInput(Action action, int glfwAction, int clicks) {
        Objects.requireNonNull(action, "action");
        if (glfwAction != PRESS || clicks <= 0 || queue.size() >= CAPACITY) {
            return false;
        }
        queue.addLast(action);
        return true;
    }

    /** The cycle action for an input event with these GLFW modifier bits: backwards while Shift is held. */
    public static Action cycleAction(int glfwModifiers) {
        return (glfwModifiers & MOD_SHIFT) != 0 ? Action.CYCLE_BACK : Action.CYCLE;
    }

    /** Hands the queued actions out in order if {@code gameplayInput}, otherwise drops them. Called once per frame. */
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

    /** The number of actions waiting for the next dispatch. */
    public int size() {
        return queue.size();
    }
}
