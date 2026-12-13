package localfieldtime.step.player;

import localfieldtime.step.LevelStepper;
import localfieldtime.step.RoundScheduler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The players' phase group of one level, the scheduler's first: at the start of round r it runs the living step
 * {@code P_(r-1)} of every player with r or more steps, since vanilla runs a living step after the level tick. While
 * it runs, ticks it schedules belong to round r - 1 ({@link LevelStepper#schedulingRound}). Server thread only.
 */
public final class PlayerRounds {
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<ServerPlayer> group;
    private final LevelStepper owner;

    public PlayerRounds(ServerLevel level, RoundScheduler scheduler, LevelStepper owner) {
        this.scheduler = scheduler;
        this.owner = owner;
        this.group = scheduler.addGroup("players", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(ServerPlayer player) {
                return PlayerItems.itemDue(player, level, PlayerRounds.this.scheduler.currentRound(), true);
            }

            @Override
            public void step(ServerPlayer player) {
                int round = PlayerRounds.this.scheduler.currentRound();
                PlayerRounds.this.owner.beginLivingStep();
                try {
                    PlayerItems.runItem(player, level, round, true);
                } finally {
                    PlayerRounds.this.owner.endLivingStep();
                }
            }
        });
    }

    /** Adds {@code player} with {@code steps} steps for this tick's extra rounds; false if refused. */
    public boolean add(ServerPlayer player, int steps) {
        return group.add(player, steps);
    }
}
