package localtime.step.player;

/**
 * Implemented by every {@code ServerPlayer} through {@code localtime.mixin.player.ServerPlayerMixin}: the player's slot for
 * its {@link PlayerStepState}, and the one private timer {@link PlayerStepper} must advance between steps.
 *
 * <p>Method names carry the {@code localtime$} prefix so they cannot collide with vanilla or other mods.
 */
public interface StepPlayer {
    /**
     * This player's step state, or {@code null} while no field has made a decision for it since its state was last
     * dropped (see {@code PlayerStepper}, "Leftovers").
     */
    PlayerStepState localtime$stepState();

    /** This player's step state, created on first use. */
    PlayerStepState localtime$stepStateOrCreate();

    /** Drops this player's step state (the player is ordinary and nothing in the current tick still needs it). */
    void localtime$clearStepState();

    /** Vanilla's {@code spawnInvulnerableTime--} from {@code ServerPlayer.tick}, for one extra local step. */
    void localtime$advanceSpawnInvulnerability();

    /**
     * Runs one living step: the body of {@code Player.tick()} (the method {@code ServerPlayer} inherits and
     * {@code doTick} calls through {@code super.tick()}), never {@code ServerPlayer.tick} or {@code doTick} (unit W3d,
     * rule P3).
     */
    void localtime$livingStep();

    /**
     * This player's recent step allowances (unit W3b, rule V1), or {@code null} if none has been recorded yet. Kept
     * beside the step state but not dropped with it, so the window still covers the ticks just after the player left
     * every field.
     */
    AllowanceWindow localtime$allowances();

    /** This player's recent step allowances, created on first use. */
    AllowanceWindow localtime$allowancesOrCreate();
}
