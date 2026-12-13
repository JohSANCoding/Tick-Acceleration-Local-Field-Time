package localtime.client.control;

/**
 * Turns a key mapping's clicks into at most one action per physical press (Local-Time.md, page 2: "A held key never
 * repeats", "Ignore repeats until release"). Pure.
 *
 * <p>Why a latch is needed: in 1.21.1 {@code KeyboardHandler.keyPress} calls {@code KeyMapping.click} for every
 * non-release action, that is for GLFW press (1) <em>and</em> repeat (2), so a held key keeps adding clicks. The
 * latch acts on the transition from released to pressed: it fires on the first click while armed, then stays
 * disarmed until a tick sees the key released.
 *
 * <p>Use once per client tick: drain all clicks with {@code consumeClick}, then call {@link #poll} with the count and
 * the key's current held state; or, when input must be ignored (a screen is open, no player), call
 * {@link #suppress} after draining.
 *
 * <p>Known limit: two complete presses inside one client tick (50 ms at normal speed) count as one, and a new press
 * in the first tick after a suppressed period is ignored until the key has been seen released.
 */
public final class KeyLatch {
    private boolean armed = true;

    /**
     * @param clicks the number of clicks drained this tick (presses and repeats)
     * @param down   whether the key is held now
     * @return true if the action should run this tick
     */
    public boolean poll(int clicks, boolean down) {
        boolean act = clicks > 0 && armed;
        if (act) {
            armed = false;
        }
        if (!down) {
            armed = true;
        }
        return act;
    }

    /**
     * Input is being ignored this tick. Disarms until the key is seen released, so a key held while a screen closes
     * does not fire from its repeats.
     */
    public void suppress() {
        armed = false;
    }

    /** Whether the next click would act. */
    public boolean isArmed() {
        return armed;
    }
}
