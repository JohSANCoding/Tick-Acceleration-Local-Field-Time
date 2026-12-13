package localtime.step;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Unit W3d, rule P2: the players' phase group of one level's {@link RoundScheduler}, registered as the scheduler's
 * first group, so in every extra round it runs before every other group. Each covered player whose final decision this
 * tick is N >= 2 steps joins it once, at its level path ({@link PlayerStepper#onLevelPath}), with N as its step count;
 * round r runs {@code P_(r-1)} then {@code L_r} for every player with N >= r ({@link PlayerStepper#runRound}). Server
 * thread only.
 */
final class PlayerRounds {
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<ServerPlayer> group;

    PlayerRounds(ServerLevel level, RoundScheduler scheduler) {
        this.scheduler = scheduler;
        this.group = scheduler.addGroup("players", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(ServerPlayer player) {
                return PlayerStepper.roundDue(player, level, PlayerRounds.this.scheduler.currentRound());
            }

            @Override
            public void step(ServerPlayer player) {
                PlayerStepper.runRound(player, level, PlayerRounds.this.scheduler.currentRound());
            }
        });
    }

    /** Adds {@code player} with {@code steps} steps for this tick's extra rounds; false if refused (see {@link RoundScheduler.Group#add}). */
    boolean add(ServerPlayer player, int steps) {
        return group.add(player, steps);
    }
}
