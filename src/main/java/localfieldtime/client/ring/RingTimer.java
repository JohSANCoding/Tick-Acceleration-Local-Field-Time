package localfieldtime.client.ring;

/**
 * When to show the radius ring. Pure. A change of the own field (on, rate, off) starts a ring that lasts
 * {@link #DURATION_MILLIS} of unpaused real time and fades over the last {@link #FADE_MILLIS}; it is timed in real
 * time because the client's tick rate follows the field. With the persistent option the ring also stays at full
 * strength while the own field is on.
 */
public final class RingTimer {
    public static final long DURATION_MILLIS = 1500L;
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
     * Moves the clock to {@code realMillis}; the time since the last call counts unless {@code paused}. Calling it more
     * often changes nothing.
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
     * Once per client tick: the own field's state as the server reports it, and the radius (0 keeps the last known).
     * A change starts the ring.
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
     * Respawn or dimension change: ends any ring at once, and the next {@link #tick} takes the own field's state
     * without a ring, so the state dropped on a transfer does not read as "turned off" on arrival. Keeps the radius.
     */
    public void onClone() {
        active = false;
        rate = 0;
        ringing = false;
        shownRate = 0;
        settling = true;
    }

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

    /** The radius in blocks; 0 if none known. */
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
