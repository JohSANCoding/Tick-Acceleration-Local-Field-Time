package localtime.clock;

/**
 * The rate of the local player's clock on the game client, {@code clientRate} (unit W3b): the rate in quarters of the
 * field covering the local player, by the server's own rule and eligibility ({@code localtime.step.PlayerStepper}),
 * otherwise 4. One client tick is one local step of the local player; everything on the client that must not follow
 * that clock (other entities, their interpolation, world time) is measured against it.
 *
 * <p>The value is written once at the start of every client tick (by {@code localtime.client.LocalPlayerClock}) and
 * read by everything in that tick and by the frame timer. It lives here, in a plain class with no Minecraft types and
 * outside the {@code localtime.client} package, because a common mixin ({@code localtime.mixin.LivingEntityLerpMixin},
 * applied on a dedicated server too) reads it: on a server it simply stays 4 and is never read on a server-side
 * entity.
 *
 * <p>Also holds the pure arithmetic of rules C1 and C3. Client main thread only.
 */
public final class ClientRate {
    /** Normal speed: one step per tick. */
    public static final int NORMAL = StepClock.QUARTERS_PER_STEP;

    private static int quarters = NORMAL;

    private ClientRate() {
    }

    /** The local player's clock rate in quarters for the current client tick; 4 when no field covers the player. */
    public static int quarters() {
        return quarters;
    }

    /**
     * Sets the rate for this client tick.
     *
     * @throws IllegalArgumentException if {@code rateQuarters} is not positive
     */
    public static void set(int rateQuarters) {
        if (rateQuarters <= 0) {
            throw new IllegalArgumentException("rate in quarters must be positive: " + rateQuarters);
        }
        quarters = rateQuarters;
    }

    /** Back to normal (login, logout, respawn, dimension change). */
    public static void reset() {
        quarters = NORMAL;
    }

    /**
     * The client's rate from the local player's state: the covering field's rate {@code fieldRate} (0 for none) if the
     * player is {@code eligible} (alive, not a spectator, riding nothing, carrying nothing, level running normally),
     * otherwise 4.
     */
    public static int decide(boolean eligible, int fieldRate) {
        return eligible && fieldRate > 0 ? fieldRate : NORMAL;
    }

    /** Rule C1: the client's tick length, vanilla's {@code vanillaMillis} times {@code 4 / clientRate}. */
    public static float tickMillis(float vanillaMillis, int clientRate) {
        return clientRate == NORMAL ? vanillaMillis : vanillaMillis * NORMAL / clientRate;
    }

    /**
     * Rule C3: an interpolation length of {@code steps} client ticks given by vanilla for 20 ticks a second, scaled to
     * the same real time at {@code clientRate}: {@code steps * clientRate / 4}, rounded, at least 1. A non-positive
     * length (no interpolation) is left as it is.
     */
    public static int lerpSteps(int steps, int clientRate) {
        if (steps <= 0 || clientRate == NORMAL) {
            return steps;
        }
        long scaled = ((long) steps * clientRate * 2 + NORMAL) / (2L * NORMAL); // round half up
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, scaled));
    }
}
