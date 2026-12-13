package localtime.client.ring;

/**
 * When to show the radius ring (Local-Time.md, page 2, "Feedback": "A brief wireframe ring marks the radius on
 * change. Offer a persistent outline"). Pure; driven once per ordinary client tick with the server's view of the own
 * field.
 *
 * <p>A change of the own field (turned on, rate changed, turned off) starts a ring of {@link #DURATION_TICKS} client
 * ticks, fading out over the last {@link #FADE_TICKS}. With the persistent option the ring also stays visible, at
 * full strength, for as long as the own field is on.
 */
public final class RingTimer {
    /** How long a ring stays after a change, in client ticks (1.5 s at 20 ticks per second). */
    public static final int DURATION_TICKS = 30;
    /** Over how many of the last ticks the ring fades out. */
    public static final int FADE_TICKS = 10;

    private boolean active;
    private int rate;
    private int radius;
    private int remaining;
    private int shownRate;
    /** Set by {@link #onClone}: the next tick takes the own field's state as it finds it, without a ring. */
    private boolean settling;

    /**
     * Once per client tick: the own field's state as the server reports it, and the server's radius (0 if unknown,
     * in which case the last known radius is kept).
     */
    public void tick(boolean active, int rateQuarters, int radius) {
        if (remaining > 0) {
            remaining--;
        }
        int rate = active ? rateQuarters : 0;
        if (radius > 0) {
            this.radius = radius;
        }
        if (settling) {
            settling = false;
        } else if (active != this.active || rate != this.rate) {
            remaining = DURATION_TICKS;
            // A ring for "turned off" carries rate 0; the renderer draws it neutral.
            shownRate = rate;
        }
        this.active = active;
        this.rate = rate;
    }

    /** Forgets everything (login, logout): no ring, own field off. */
    public void reset() {
        active = false;
        rate = 0;
        radius = 0;
        remaining = 0;
        shownRate = 0;
        settling = false;
    }

    /**
     * The local player was replaced (respawn or dimension change): the ring belonged to the old place. Ends any ring,
     * the persistent outline included, at once, and the next {@link #tick} records the own field's state as it finds it without starting a ring, so
     * the state the client drops on a transfer does not read as "turned off" at the arrival point. Changes after that
     * tick ring as usual. The radius, a server setting, is kept.
     */
    public void onClone() {
        active = false;
        rate = 0;
        remaining = 0;
        shownRate = 0;
        settling = true;
    }

    /** Whether a ring should be drawn now. */
    public boolean visible(boolean persistent) {
        return radius > 0 && (remaining > 0 || (persistent && active));
    }

    /**
     * The ring's opacity, 0 to 1, for a frame {@code partialTick} (0 to 1) of the way into the current client tick.
     */
    public float alpha(float partialTick, boolean persistent) {
        if (radius <= 0) {
            return 0.0F;
        }
        if (persistent && active) {
            return 1.0F;
        }
        float left = remaining - partialTick;
        if (left <= 0.0F) {
            return 0.0F;
        }
        return left >= FADE_TICKS ? 1.0F : left / FADE_TICKS;
    }

    /** The rate the ring shows in quarter-steps: the own field's current rate, or 0 for a "turned off" ring. */
    public int shownRate(boolean persistent) {
        return persistent && active ? rate : shownRate;
    }

    /** The ring's radius in blocks; 0 if none known. */
    public int radius() {
        return radius;
    }

    /** Client ticks left of the brief ring. */
    public int remaining() {
        return remaining;
    }
}
