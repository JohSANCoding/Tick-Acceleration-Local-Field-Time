package localfieldtime.step.player;

/**
 * Implemented by every {@code ServerPlayer} through {@code ServerPlayerMixin}: the player's {@link PlayerStepState} and
 * allowance window, its living step, and the one private timer {@link PlayerStepper} must advance between steps.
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

    /** Vanilla's {@code spawnInvulnerableTime--} from {@code ServerPlayer.tick}, for one extra local step. */
    void localfieldtime$advanceSpawnInvulnerability();

    /**
     * Runs one living step: the body of {@code Player.tick()} that {@code doTick} calls through {@code super.tick()},
     * never {@code ServerPlayer.tick} or {@code doTick}.
     */
    void localfieldtime$livingStep();

    /**
     * This player's recent step allowances, or {@code null} if none has been recorded yet. Not dropped with the step
     * state, so the window still covers the ticks just after the player left every field.
     */
    AllowanceWindow localfieldtime$allowances();

    /** This player's recent step allowances, created on first use. */
    AllowanceWindow localfieldtime$allowancesOrCreate();
}
