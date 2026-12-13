package localtime.step;

/**
 * Implemented by every {@code ServerPlayer} through {@code localtime.mixin.ServerPlayerMixin}: the player's slot for
 * its {@link PlayerStepState}, and the one private timer {@link PlayerStepper} must advance between steps.
 *
 * <p>Method names carry the {@code localtime$} prefix so they cannot collide with vanilla or other mods.
 */
public interface StepPlayer {
    /** This player's step state, or {@code null} while no field has ever made a decision for it. */
    PlayerStepState localtime$stepState();

    /** This player's step state, created on first use. */
    PlayerStepState localtime$stepStateOrCreate();

    /** Vanilla's {@code spawnInvulnerableTime--} from {@code ServerPlayer.tick}, for one extra local step. */
    void localtime$advanceSpawnInvulnerability();
}
