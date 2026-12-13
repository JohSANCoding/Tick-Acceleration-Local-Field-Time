package localfieldtime.step.player;

/**
 * Implemented by every {@code ServerPlayer} through {@code ServerPlayerMixin}: the player's {@link PlayerStepState} and
 * allowance window, its living step, and the private remainder of its time-since-rest statistic, which the per-step
 * work after each living step advances ({@link PlayerItems}).
 */
public interface StepPlayer {
    /**
     * This player's step state, or {@code null} while no field has made a decision for it since the state was last
     * dropped (when it is uncovered and nothing in the tick still needs it).
     */
    PlayerStepState localfieldtime$stepState();

    /** This player's step state, created on first use. */
    PlayerStepState localfieldtime$stepStateOrCreate();

    /** Drops this player's step state (the player is ordinary and nothing in the current tick still needs it). */
    void localfieldtime$clearStepState();

    /**
     * Runs the body of {@code Player.tick()} that {@code doTick} calls through {@code super.tick()}, never
     * {@code ServerPlayer.tick} or {@code doTick}. A living step is this and then {@link PlayerItems}' per-step work.
     */
    void localfieldtime$livingStep();

    /** The fraction of a time-since-rest award carried between {@code doTick} calls (NeoForge's day-clock rate). */
    float localfieldtime$restRemainder();

    /** Sets the fraction returned by {@link #localfieldtime$restRemainder()}. */
    void localfieldtime$setRestRemainder(float remainder);

    /**
     * This player's recent step allowances, or {@code null} if none has been recorded yet. Not dropped with the step
     * state, so the window still covers the ticks just after the player left every field.
     */
    AllowanceWindow localfieldtime$allowances();

    /** This player's recent step allowances, created on first use. */
    AllowanceWindow localfieldtime$allowancesOrCreate();
}
