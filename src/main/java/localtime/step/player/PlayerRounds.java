package localtime.step.player;

import localtime.step.LevelStepper;
import localtime.step.RoundScheduler;
import localtime.step.entity.EntityStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Unit W3d, rule P2: the players' phase group of one level's {@link RoundScheduler}, registered as the scheduler's
 * first group, so in every extra round it runs before every other group. Each covered player whose final decision this
 * tick is N >= 2 steps joins it once, at its level path ({@link PlayerStepper#onLevelPath}), with N as its step count;
 * at the start of round r it runs that player's living step {@code P_(r-1)} for every player with N >= r
 * ({@link PlayerItems#runItem}). The player's level-path item {@code L_r} of the same round runs later, from its slot
 * in the entities' group ({@link EntityStepper}), at its place in the entity order.
 *
 * <p>While a {@code P_(r-1)} runs, the round its scheduled ticks are shifted for (rule S4) is r - 1, the step it belongs
 * to ({@link LevelStepper#schedulingRound}). Server thread only.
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

    /** Adds {@code player} with {@code steps} steps for this tick's extra rounds; false if refused (see {@link RoundScheduler.Group#add}). */
    public boolean add(ServerPlayer player, int steps) {
        return group.add(player, steps);
    }
}
