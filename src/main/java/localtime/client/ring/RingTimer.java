package localtime.client.ring;

/**
 * When to show the radius ring (Local-Time.md, page 2, "Feedback": "A brief wireframe ring marks the radius on
 * change. Offer a persistent outline"). Pure; driven with the server's view of the own field once per client tick and
 * with the real time once per frame.
 *
 * <p>A change of the own field (turned on, rate changed, turned off) starts a ring of {@link #DURATION_MILLIS}
 * milliseconds of real time, fading out over the last {@link #FADE_MILLIS}. The client's tick rate follows the field
 * (D31), so the ring is timed in real time, not in client ticks: it lasts 1.5 s at every rate. Time while the game is
 * paused is not counted ({@link #advance}). With the persistent option the ring also stays visible, at full strength,
 * for as long as the own field is on.
 */
public final class RingTimer {
    /** How long a ring stays after a change, in milliseconds of unpaused real time (30 ticks at 20 per second). */
    public static final long DURATION_MILLIS = 1500L;
    /** Over how many of the last milliseconds the ring fades out (10 ticks at 20 per second). */
    public static final long FADE_MILLIS = 500L;

    private boolean active;
    private int rate;
    private int radius;
    private int shownRate;
    /** Set by {@link #onClone}: the next tick takes the own field's state as it finds it, without a ring. */
    private boolean settling;

    /** Unpaused real time in milliseconds, summed by {@link #advance}. */
    private long clock;
    /** The real time of the last {@link #advance}; valid once {@link #haveReal} is set. */
    private long lastReal;
    private boolean haveReal;
    /** Whether a brief ring was started; it shows until {@link #clock} is {@link #DURATION_MILLIS} past its start. */
    private boolean ringing;
    private long startedAt;

    /**
     * Moves the timer's clock to the real time {@code realMillis} (any monotonic millisecond clock). The time since the
     * last call counts towards the ring's life unless {@code paused}. Called once per frame and before each
     * {@link #tick}; calling it more often changes nothing.
     */
    public void advance(long realMillis, boolean paused) {
        if (haveReal) {
            long delta = realMillis - lastReal;
            if (delta > 0 && !paused) {
                clock += delta;
            }
        }
        lastReal = realMillis;
        haveReal = true;
    }

    /**
     * Once per client tick: the own field's state as the server reports it, and the server's radius (0 if unknown,
     * in which case the last known radius is kept). A change starts the ring at the clock's current time.
     */
    public void tick(boolean active, int rateQuarters, int radius) {
        int rate = active ? rateQuarters : 0;
        if (radius > 0) {
            this.radius = radius;
        }
        if (settling) {
            settling = false;
        } else if (active != this.active || rate != this.rate) {
            ringing = true;
            startedAt = clock;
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
        ringing = false;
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
        ringing = false;
        shownRate = 0;
        settling = true;
    }

    /** Whether a ring should be drawn now. */
    public boolean visible(boolean persistent) {
        return radius > 0 && (remainingMillis() > 0 || (persistent && active));
    }

    /** The ring's opacity now, 0 to 1. */
    public float alpha(boolean persistent) {
        if (radius <= 0) {
            return 0.0F;
        }
        if (persistent && active) {
            return 1.0F;
        }
        long left = remainingMillis();
        if (left <= 0) {
            return 0.0F;
        }
        return left >= FADE_MILLIS ? 1.0F : (float) left / FADE_MILLIS;
    }

    /** The rate the ring shows in quarter-steps: the own field's current rate, or 0 for a "turned off" ring. */
    public int shownRate(boolean persistent) {
        return persistent && active ? rate : shownRate;
    }

    /** The ring's radius in blocks; 0 if none known. */
    public int radius() {
        return radius;
    }

    /** Unpaused milliseconds left of the brief ring; 0 if none. */
    public long remainingMillis() {
        if (!ringing) {
            return 0L;
        }
        long left = DURATION_MILLIS - (clock - startedAt);
        return left > 0 ? left : 0L;
    }
}
