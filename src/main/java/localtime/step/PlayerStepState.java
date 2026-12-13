package localtime.step;

import localtime.clock.StepClock;

/**
 * The step bookkeeping of one player (unit W3a): the player's quarter-step phase, the step count decided for the
 * current server tick and the tick and level that decision belongs to. Pure: no Minecraft types (a level is an opaque
 * identity token), so it is testable on a plain JVM. {@link PlayerStepper} owns the Minecraft side.
 *
 * <p><b>One decision per server tick.</b> {@link #decide} and {@link #hold} record a decision for a server tick in a
 * level; a second call for the same tick is ignored, so a player who changes dimension during a tick and is seen by a
 * second level's snapshot keeps the first decision. A decision only counts for the tick and level it was made in:
 * {@link #stepsAt} returns 1 (ordinary) for any other tick or level, which covers a player who joined after the
 * snapshot, a player whose level took no snapshot this tick and a player who changed dimension after it.
 *
 * <p><b>Phase.</b> A phase is carried into a decision only from a decision made in the previous server tick in the
 * same level. Otherwise it starts again from 0: the same exit rule as for entities (Local-Time.md, page 3, item 1:
 * "Clear transient phase on removal, unload or final exit"). An ordinary decision (not covered, spectator, mounted)
 * drops it. {@link #hold} (tick-rate manager not running normally) keeps it.
 *
 * <p><b>Level path.</b> {@link #markLevelPath} records that the player's level-path tick ({@code ServerPlayer.tick},
 * reached from the level's entity loop) ran in a server tick, so the connection path knows whether the per-step work
 * that vanilla does on the level path (the tick counter and the hurt and spawn immunity timers) happened this tick.
 *
 * <p>Ticks are {@code MinecraftServer.getTickCount()} values. {@link Integer#MIN_VALUE} means "never"; a real tick of
 * that value (after about 3.4 years of uptime) would be mistaken for "never" once, which costs at most one step.
 */
public final class PlayerStepState {
    /** "No tick". */
    static final int NEVER = Integer.MIN_VALUE;

    private int phase;
    private int steps = 1;
    private int decidedTick = NEVER;
    private Object decidedIn;
    private int levelPathTick = NEVER;

    /**
     * Decides the steps of tick {@code tick} in {@code level}: covered by a field of {@code rateQuarters} when that is
     * positive, ordinary (one step, phase dropped) when it is 0. Returns false, and changes nothing, if a decision for
     * {@code tick} already exists.
     *
     * @throws IllegalArgumentException if {@code rateQuarters} is negative
     */
    public boolean decide(int tick, Object level, int rateQuarters) {
        if (rateQuarters < 0) {
            throw new IllegalArgumentException("rate in quarters must not be negative: " + rateQuarters);
        }
        if (decidedTick == tick) {
            return false;
        }
        if (rateQuarters == 0) {
            steps = 1;
            phase = 0;
        } else {
            int carried = carriesPhase(tick, level) ? phase : 0;
            steps = StepClock.steps(carried, rateQuarters);
            phase = StepClock.nextPhase(carried, rateQuarters);
        }
        decidedTick = tick;
        decidedIn = level;
        return true;
    }

    /**
     * Records an ordinary tick (one step) that leaves the phase untouched: for ticks in which the tick-rate manager is
     * not running normally. The phase survives only if it would have been carried into a decision now. Returns false,
     * and changes nothing, if a decision for {@code tick} already exists.
     */
    public boolean hold(int tick, Object level) {
        if (decidedTick == tick) {
            return false;
        }
        if (!carriesPhase(tick, level)) {
            phase = 0;
        }
        steps = 1;
        decidedTick = tick;
        decidedIn = level;
        return true;
    }

    private boolean carriesPhase(int tick, Object level) {
        return decidedIn == level && decidedTick == tick - 1;
    }

    /** Drops the phase (for example when the player's level no longer has any field). */
    public void clearPhase() {
        phase = 0;
    }

    /** Steps the player takes in tick {@code tick} while in {@code level}: the decision for that tick, otherwise 1. */
    public int stepsAt(int tick, Object level) {
        return decidedTick == tick && decidedIn == level ? steps : 1;
    }

    /**
     * The phase (0 to 3) of the player in {@code level} during tick {@code tick}: the phase left by this tick's
     * decision, or, before this tick's snapshot, by the previous tick's; otherwise 0.
     */
    public int phaseAt(int tick, Object level) {
        return decidedIn == level && (decidedTick == tick || decidedTick == tick - 1) ? phase : 0;
    }

    /** Records that the player's level-path tick ran in tick {@code tick}. */
    public void markLevelPath(int tick) {
        levelPathTick = tick;
    }

    /** Whether the player's level-path tick ran in tick {@code tick}. */
    public boolean levelPathRan(int tick) {
        return levelPathTick == tick;
    }

    @Override
    public String toString() {
        return "PlayerStepState[phase=" + phase + ", steps=" + steps + ", decidedTick=" + decidedTick + "]";
    }
}
