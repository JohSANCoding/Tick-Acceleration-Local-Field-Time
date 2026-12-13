package localtime.step.player;

/**
 * Implemented by every {@code ServerPlayer} through {@code ServerPlayerMixin}: the player's {@link PlayerStepState} and
 * allowance window, its living step, and the one private timer {@link PlayerStepper} must advance between steps.
 */
public interface StepPlayer {
    /**
     * This player's step state, or {@code null} while no field has made a decision for it since the state was last
     * dropped (when it is uncovered and nothing in the tick still needs it).
     */
    PlayerStepState localtime$stepState();

    /** This player's step state, created on first use. */
    PlayerStepState localtime$stepStateOrCreate();

    /** Drops this player's step state (the player is ordinary and nothing in the current tick still needs it). */
    void localtime$clearStepState();

    /** Vanilla's {@code spawnInvulnerableTime--} from {@code ServerPlayer.tick}, for one extra local step. */
    void localtime$advanceSpawnInvulnerability();

    /**
     * Runs one living step: the body of {@code Player.tick()} that {@code doTick} calls through {@code super.tick()},
     * never {@code ServerPlayer.tick} or {@code doTick}.
     */
    void localtime$livingStep();

    /**
     * This player's recent step allowances, or {@code null} if none has been recorded yet. Not dropped with the step
     * state, so the window still covers the ticks just after the player left every field.
     */
    AllowanceWindow localtime$allowances();

    /** This player's recent step allowances, created on first use. */
    AllowanceWindow localtime$allowancesOrCreate();
}
