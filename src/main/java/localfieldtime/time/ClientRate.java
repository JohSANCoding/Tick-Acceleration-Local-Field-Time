package localfieldtime.time;

import java.util.function.ToIntFunction;
import localfieldtime.rate.StepClock;

/**
 * The rate in quarters of the local player's clock on the client (4 outside a field), set at the start of each client
 * tick by {@code LocalPlayerClock}, with the arithmetic of the client's tick length and interpolation lengths. Plain
 * and outside {@code localfieldtime.client} as a common mixin ({@code LivingEntityLerpMixin}) reads it; on a dedicated
 * server it stays 4. Client main thread only.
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
     * player is {@code eligible} (alive, not a spectator, alone in its ride group and carrying nothing, level running
     * normally), otherwise 4.
     */
    public static int decide(boolean eligible, int fieldRate) {
        return eligible && fieldRate > 0 ? fieldRate : NORMAL;
    }

    /** The client's tick length, vanilla's {@code vanillaMillis} times {@code 4 / clientRate}. */
    public static float tickMillis(float vanillaMillis, int clientRate) {
        return clientRate == NORMAL ? vanillaMillis : vanillaMillis * NORMAL / clientRate;
    }

    /**
     * An interpolation length of {@code steps} calls given by vanilla for 20 calls a second, scaled to the same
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
     * The rate (quarters) at which an entity's tick is actually called on the client: a slower entity is called
     * {@code entityRate / clientRate} times per client tick, a faster one at most once, hence the minimum. Pass
     * {@code clientRate} for an entity that is never governed.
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
     * For one entity of a client level: vanilla's {@code steps} scaled by the entity's call rate (the registered rule,
     * or the client's rate if none).
     */
    public static int lerpStepsFor(Object entity, int steps) {
        ToIntFunction<Object> rule = callRateRule;
        int callRate = rule == null ? quarters : rule.applyAsInt(entity);
        return lerpSteps(steps, callRate);
    }
}
