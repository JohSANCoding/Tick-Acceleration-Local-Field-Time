package localtime.client.control;

/**
 * Short jump and sneak taps at slow rates (unit W3b, review point 2). Pure.
 *
 * <p>Vanilla's {@code KeyboardInput.tick} samples {@code isDown()} of the jump and sneak keys once per local-player
 * tick. At 1/4x the client ticks 5 times a second, so a key pressed and released between two ticks (a 75 ms tap) is
 * never seen. This latch remembers a press of either key made since the previous local-player tick with no screen
 * open, and makes {@code jumping} (or {@code shiftKeyDown}) true for the next tick even if the key has been released.
 *
 * <ul>
 *   <li>{@link #press}: at the input event of a press of the key (not a repeat), if gameplay input applies (no screen
 *       or overlay open). A sneak key in toggle mode is not latched: its state does not depend on the key being held.
 *       </li>
 *   <li>{@link #apply}: once per local-player tick, right after vanilla's sample. With gameplay input, a latched key
 *       makes the sampled value true; without (a screen opened since the press) nothing is applied. The latch is empty
 *       afterwards either way, so several taps between two ticks give one tick.</li>
 *   <li>A held key is sampled true by vanilla anyway: the latch adds nothing to it.</li>
 *   <li>{@link #clear}: login, logout, respawn.</li>
 * </ul>
 */
public final class TapLatch {
    /** The two latched keys. */
    public enum Key { JUMP, SNEAK }

    /** The movement input after {@link #apply}. */
    public record Result(boolean jumping, boolean shiftKeyDown) {
    }

    private boolean jump;
    private boolean sneak;

    /**
     * Whether the latch is in use at all: only while the client runs slower than normal ({@code clientRate} below 4
     * quarters) and gameplay input applies. With no field, and at normal and fast rates, vanilla's sampling is left as
     * it is: a tap that falls between two ordinary ticks is missed, as in vanilla.
     */
    public static boolean applies(int clientRate, boolean gameplayInput) {
        return gameplayInput && clientRate < 4;
    }

    /**
     * A press of {@code key} (not a repeat or release).
     *
     * @param gameplayInput whether no screen or overlay is open and there is a player
     * @param toggleMode    whether the key is in toggle mode (sneak only); such a press is not latched
     * @return true if latched
     */
    public boolean press(Key key, boolean gameplayInput, boolean toggleMode) {
        if (!gameplayInput || toggleMode) {
            return false;
        }
        if (key == Key.JUMP) {
            jump = true;
        } else {
            sneak = true;
        }
        return true;
    }

    /**
     * Once per local-player tick, after vanilla sampled {@code jumping} and {@code shiftKeyDown}: the values to use.
     * Empties the latch.
     */
    public Result apply(boolean jumping, boolean shiftKeyDown, boolean gameplayInput) {
        boolean j = jumping || (gameplayInput && jump);
        boolean s = shiftKeyDown || (gameplayInput && sneak);
        clear();
        return new Result(j, s);
    }

    /** Whether a key is latched for the next tick. */
    public boolean latched(Key key) {
        return key == Key.JUMP ? jump : sneak;
    }

    /** Forgets both latches. */
    public void clear() {
        jump = false;
        sneak = false;
    }
}
