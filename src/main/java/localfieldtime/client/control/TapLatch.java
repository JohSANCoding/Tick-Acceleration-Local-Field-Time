package localfieldtime.client.control;

/**
 * Short jump and sneak taps at slow rates. Pure. Vanilla samples the keys once per local-player tick, so at 1/4x
 * (5 ticks a second) a 75 ms tap between two ticks is never seen. This latch remembers a press since the previous tick
 * and makes the sampled value true for the next tick; several taps between two ticks give one tick. A sneak key in
 * toggle mode is not latched.
 */
public final class TapLatch {
    public enum Key { JUMP, SNEAK }

    /** The movement input after {@link #apply}. */
    public record Result(boolean jumping, boolean shiftKeyDown) {
    }

    private boolean jump;
    private boolean sneak;

    /**
     * Whether the latch is in use: only while the client runs slower than normal and gameplay input applies. At normal
     * and fast rates vanilla's sampling is left as it is.
     */
    public static boolean applies(int clientRate, boolean gameplayInput) {
        return gameplayInput && clientRate < 4;
    }

    /** A press of {@code key} (not a repeat or release); returns true if latched. */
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
     * Once per local-player tick, after vanilla's sample: the values to use. Empties the latch; nothing is applied if a
     * screen opened since the press.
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

    public void clear() {
        jump = false;
        sneak = false;
    }
}
