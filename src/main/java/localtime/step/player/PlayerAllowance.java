package localtime.step.player;

import net.minecraft.server.level.ServerPlayer;

/**
 * Unit W3b, rule V1: a stepped player's movement allowance for the server's movement checks: the largest step
 * allowance of the current server tick and the two before it, kept in the player's {@link AllowanceWindow}. Server
 * thread only.
 */
public final class PlayerAllowance {
    private PlayerAllowance() {
    }

    /**
     * Records {@code steps}, the final allowance of the current server tick, in {@code player}'s allowance window
     * (unit W3b, rule V1). Called from the connection path once the decision is final.
     */
    static void recordAllowance(ServerPlayer player, int steps) {
        ((StepPlayer) player).localtime$allowancesOrCreate().record(player.server.getTickCount(), steps);
    }

    /**
     * The largest step allowance {@code player} had in the current server tick and the two before it, at least 1
     * (unit W3b, rule V1): {@link PlayerStepper#stepsThisTick} now, and what {@link #recordAllowance} kept for the two
     * ticks before.
     */
    public static int recentAllowance(ServerPlayer player) {
        int now = PlayerStepper.stepsThisTick(player);
        AllowanceWindow window = ((StepPlayer) player).localtime$allowances();
        int recent = window == null ? 1 : window.max(player.server.getTickCount());
        return Math.max(now, recent);
    }
}
