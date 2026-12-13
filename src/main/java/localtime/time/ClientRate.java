package localtime.time;

import java.util.function.ToIntFunction;
import localtime.rate.StepClock;

/**
 * The rate of the local player's clock on the game client, {@code clientRate} (unit W3b): the rate in quarters of the
 * field covering the local player, by the server's own rule and eligibility ({@code localtime.step.player.PlayerStepper}),
 * otherwise 4. One client tick is one local step of the local player; everything on the client that must not follow
 * that clock (other entities, their interpolation, world time) is measured against it.
 *
 * <p>The value is written once at the start of every client tick (by {@code localtime.client.LocalPlayerClock}) and
 * read by everything in that tick and by the frame timer. It lives here, in a plain class with no Minecraft types and
 * outside the {@code localtime.client} package, because a common mixin ({@code localtime.mixin.entity.LivingEntityLerpMixin},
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
     * Rule C3: an interpolation length of {@code steps} calls given by vanilla for 20 calls a second, scaled to the same
     * real time for an entity whose tick is called {@code 5 * callRate} times a second: {@code steps * callRate / 4},
     * rounded, at least 1. A non-positive length (no interpolation) is left as it is.
     */
    public static int lerpSteps(int steps, int callRate) {
        if (steps <= 0 || callRate == NORMAL) {
            return steps;
        }
        long scaled = ((long) steps * callRate * 2 + NORMAL) / (2L * NORMAL); // round half up
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, scaled));
    }

    /**
     * Rule C3, per entity: the rate (quarters) at which an entity's tick is actually called on the client, with
     * {@code 5 * callRate} calls a second. A governed root at {@code entityRate} below the client's rate earns
     * {@code entityRate / clientRate} calls per client tick on average, so {@code 5 * entityRate} a second; a living
     * root above the client's rate is called at most once per client tick, so {@code 5 * clientRate} a second. Hence
     * {@code min(entityRate, clientRate)}. An entity that is never governed (pass {@code clientRate} as its rate) is
     * called once per client tick.
     */
    public static int lerpCallRate(int entityRate, int clientRate) {
        return Math.min(entityRate, clientRate);
    }

    /**
     * The client's rule for an entity's call rate ({@link #lerpCallRate}), registered by client code; {@code null}
     * (never set, and always on a dedicated server) means once per client tick. Takes the entity as {@code Object} so
     * that this class needs no Minecraft types.
     */
    private static volatile ToIntFunction<Object> callRateRule;

    /** Registers the client's per-entity call rate rule (client setup only). */
    public static void setCallRateRule(ToIntFunction<Object> rule) {
        callRateRule = rule;
    }

    /**
     * Rule C3 for one entity of a client level: vanilla's {@code steps} scaled by the entity's call rate (the
     * registered rule, or the client's rate if none).
     */
    public static int lerpStepsFor(Object entity, int steps) {
        ToIntFunction<Object> rule = callRateRule;
        int callRate = rule == null ? quarters : rule.applyAsInt(entity);
        return lerpSteps(steps, callRate);
    }
}
