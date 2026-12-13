package localfieldtime.step.player;

import net.minecraft.server.level.ServerPlayer;

/**
 * A stepped player's movement allowance for the server's movement checks: the largest step allowance of the current
 * server tick and the two before it, kept in the player's {@link AllowanceWindow}. Server thread only.
 */
public final class PlayerAllowance {
    private PlayerAllowance() {
    }

    /**
     * Records {@code steps}, the final allowance of the current server tick, in {@code player}'s allowance window.
     * Called from the connection path once the decision is final.
     */
    static void recordAllowance(ServerPlayer player, int steps) {
        ((StepPlayer) player).localfieldtime$allowancesOrCreate()
                .record(player.level().getServer().getTickCount(), steps);
    }

    /** The largest step allowance {@code player} had in the current server tick and the two before it, at least 1. */
    public static int recentAllowance(ServerPlayer player) {
        int now = PlayerStepper.stepsThisTick(player);
        AllowanceWindow window = ((StepPlayer) player).localfieldtime$allowances();
        int recent = window == null ? 1 : window.max(player.level().getServer().getTickCount());
        return Math.max(now, recent);
    }
}
