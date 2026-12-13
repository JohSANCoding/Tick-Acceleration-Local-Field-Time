package localfieldtime.step.player;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.stats.Stats;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;

/**
 * Runs a stepped player's items: level-path work {@code L_k} and living steps {@code P_k} in the level's extra rounds
 * (from the players' and entities' groups, or among its group's passengers), and on the connection path whatever the
 * rounds left. Which items have run is kept in {@link PlayerStepState}. Server thread only.
 */
public final class PlayerItems {
    /** Normally null; set only by tests. */
    private static PlayerStepper.LevelItemObserver levelItemObserver;

    /** The items of a round's slots; reused (server thread only, rounds are not re-entrant). */
    private static final RoundItems ROUND_ITEMS = new RoundItems();

    private PlayerItems() {
    }

    /** Sets (or, with {@code null}, removes) the test observer of level-path items. Server thread only. */
    static void setLevelItemObserver(PlayerStepper.LevelItemObserver observer) {
        levelItemObserver = observer;
    }

    /**
     * The recheck before {@code player}'s item of round {@code round}: {@code P_(round-1)} ({@code living}) or
     * {@code L_round} is due and the player is alive, in {@code level} and seated as committed. A due player that fails
     * the second part is stopped for the rest of the tick.
     */
    public static boolean itemDue(ServerPlayer player, ServerLevel level, int round, boolean living) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        int tick = player.level().getServer().getTickCount();
        if (s == null || !(living ? s.livingDue(tick, round) : s.levelDue(tick, round))) {
            return false;
        }
        if (!PlayerDecisions.isLiving(player) || player.level() != level
                || !PlayerDecisions.ridingUnchanged(player, s)) {
            s.stop(tick);
            return false;
        }
        return true;
    }

    /**
     * A riding {@code player}'s turn among the passengers of {@code vehicle} in an extra round, in place of vanilla's
     * {@code tickPassenger}: its {@code L_round}, then vanilla's seating of it on its vehicle.
     */
    public static void stepRidingPlayer(ServerPlayer player, Entity vehicle, ServerLevel level, int round) {
        if (itemDue(player, level, round, false)) {
            runItem(player, level, round, false);
        }
        // As ServerPlayer.rideTick does: the distance the seat moved counts for the riding statistics. A mount the
        // client moves does not move here; its distance is credited in handleMoveVehicle.
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        vehicle.positionRider(player);
        player.checkRidingStatistics(player.getX() - x, player.getY() - y, player.getZ() - z);
    }

    /**
     * Runs {@code player}'s item of round {@code round}: {@code P_(round-1)} from the players' group ({@code living}),
     * or {@code L_round} from its slot in the entities' group.
     */
    public static void runItem(ServerPlayer player, ServerLevel level, int round, boolean living) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        if (s == null) {
            return;
        }
        RoundItems items = ROUND_ITEMS;
        if (items.player != null) {
            return; // never expected: an item of a round inside another one
        }
        items.player = player;
        items.level = level;
        items.state = s;
        items.base = s.snapshotTickCount();
        try {
            int tick = player.level().getServer().getTickCount();
            if (living) {
                s.runLiving(tick, round, items);
            } else {
                s.runLevel(tick, round, items);
            }
        } finally {
            items.player = null;
            items.level = null;
            items.state = null;
        }
    }

    /**
     * The connection path's {@code Player.tick()} call, which {@code vanilla} runs: makes the decision final, records
     * the allowance, runs the remaining living steps and leaves the tick counter at its snapshot plus steps taken.
     */
    static void onLivingCall(ServerPlayer self, PlayerStepState s, Runnable vanilla) {
        if (PlayerStepper.droppable(self, s)) {
            // No covered decision this tick: ordinary (one step), and both paths of this tick are done with the state.
            vanilla.run();
            ((StepPlayer) self).localfieldtime$clearStepState();
            return;
        }
        int steps = PlayerDecisions.useDecision(self, s);
        PlayerAllowance.recordAllowance(self, steps);
        if (steps == 1) {
            s.setVanillaTail(true);
            vanilla.run();
            return;
        }
        s.setVanillaTail(false); // until a living step runs on this call
        boolean levelPath = levelPathRan(self, s);
        // The counter is set from its snapshot value only if vanilla's level path advanced it this tick.
        boolean counter = counterAdvanced(self, s, levelPath);
        int base = s.snapshotTickCount();
        if (steps <= 0) {
            if (counter) {
                self.tickCount = base;
            }
            return; // a 0-step tick: no living simulation; the rest of doTick still runs once
        }
        // What the level's rounds left of this tick's items (normally only P_N, vanilla's own call).
        int taken = runConnection(self, s, steps, levelPath, counter, vanilla);
        if (counter) {
            self.tickCount = base + taken;
        }
    }

    /**
     * The connection path's living simulation of an N-step tick (N >= 1): runs what the rounds left
     * ({@link PlayerStepState#runConnection}), with {@code vanilla} (the wrapped {@code Player.tick()} call of
     * {@code doTick}) as the living step. {@code counter}: whether the tick counter is set from its snapshot value.
     *
     * @return the living steps taken in this tick, rounds included
     */
    static int runConnection(ServerPlayer player, PlayerStepState s, int steps, boolean levelPath, boolean counter,
            Runnable vanilla) {
        ConnectionItems items = new ConnectionItems(player, s, counter, vanilla);
        int taken = s.runConnection(player.level().getServer().getTickCount(), steps, levelPath, items);
        // The per-step work still owed (that of the last living step run here) is vanilla's, right after this call.
        s.setVanillaTail(items.tailOwed);
        return taken;
    }

    /**
     * The per-step work {@code ServerPlayer.doTick} runs right after its {@code Player.tick()} call, for a living step
     * the mod runs itself: the container check, the food tick and the play statistics, time since rest included with
     * NeoForge's remainder for the day clock's rate. Vanilla's own code, in vanilla's order.
     */
    static void livingStepTail(ServerPlayer player) {
        if (!player.containerMenu.stillValid(player)) {
            player.closeContainer();
            player.containerMenu = player.inventoryMenu;
        }
        player.getFoodData().tick(player);
        player.awardStat(Stats.PLAY_TIME);
        player.awardStat(Stats.TOTAL_WORLD_TIME);
        if (player.isAlive()) {
            player.awardStat(Stats.TIME_SINCE_DEATH);
        }
        if (player.isDiscrete()) {
            player.awardStat(Stats.CROUCH_TIME);
        }
        StepPlayer rest = (StepPlayer) player;
        if (player.isSleeping()) {
            rest.localfieldtime$setRestRemainder(0.0F);
            return;
        }
        ServerLevel level = player.level();
        Optional<Holder<WorldClock>> clock = level.dimensionType().defaultClock();
        if (clock.isEmpty() || !level.getGameRules().get(GameRules.ADVANCE_TIME)) {
            player.awardStat(Stats.TIME_SINCE_REST);
            return;
        }
        float speed = level.clockManager().getRate(clock.get());
        int fullTicks = (int) speed;
        float remainder = rest.localfieldtime$restRemainder() + speed;
        if (remainder >= 1.0F) {
            remainder = 0.0F;
            fullTicks++;
        }
        rest.localfieldtime$setRestRemainder(remainder);
        for (int i = 0; i < fullTicks; i++) {
            player.awardStat(Stats.TIME_SINCE_REST);
        }
    }

    /**
     * {@code L_k} outside vanilla's level path, in vanilla's order: the counter (snapshot + k, if set at all), one
     * mining-clock call and {@code invulnerableTime--}.
     */
    private static void levelItem(ServerPlayer player, int base, int k, boolean counter) {
        PlayerStepper.LevelItemObserver o = levelItemObserver;
        if (o != null) {
            o.levelItem(player, k);
        }
        if (counter) {
            player.tickCount = base + k;
        }
        player.gameMode.tick();
        if (player.invulnerableTime > 0) {
            player.invulnerableTime--;
        }
    }

    /** A round's items: the living step is wrapped the way the connection tick wraps {@code doTick}. */
    private static final class RoundItems implements PlayerStepState.Items {
        ServerPlayer player;
        ServerLevel level;
        PlayerStepState state;
        int base;

        @Override
        public boolean canContinue() {
            return PlayerDecisions.isLiving(player) && player.level() == level
                    && PlayerDecisions.ridingUnchanged(player, state);
        }

        @Override
        public void reposition() {
            // not used in rounds: livingStep puts the player back itself
        }

        @Override
        public void levelItem(int k) {
            PlayerItems.levelItem(player, base, k, true);
        }

        @Override
        public void livingStep(int k, boolean vanillaCall) {
            ServerPlayer p = player;
            ServerGamePacketListenerImpl connection = p.connection;
            // What ServerGamePacketListenerImpl.tickPlayer does around doTick: firstGood := the current position (the
            // connection's firstGood is stale during the level tick: it is from the previous connection tick), old
            // position := current, the step, then back to firstGood (which a dimension change inside the step resets).
            if (connection != null) {
                connection.resetPosition();
            }
            p.xo = p.getX();
            p.yo = p.getY();
            p.zo = p.getZ();
            // Unconditional, unlike the connection path: round items run only when the level path ran this tick
            // (PlayerStepState.roundOpen), which is what makes the counter the mod's to set.
            p.tickCount = base + k;
            ((StepPlayer) p).localfieldtime$livingStep();
            livingStepTail(p);
            if (connection != null) {
                FirstGoodPosition good = (FirstGoodPosition) connection;
                p.absSnapTo(good.localfieldtime$firstGoodX(), good.localfieldtime$firstGoodY(),
                        good.localfieldtime$firstGoodZ(),
                        p.getYRot(), p.getXRot());
            }
        }
    }

    /**
     * The connection path's items: the living step is vanilla's wrapped call. A step's per-step work is owed until the
     * next item: then the mod runs it; if none follows, vanilla runs it right after the wrapped call.
     */
    private static final class ConnectionItems implements PlayerStepState.Items {
        private final ServerPlayer player;
        private final PlayerStepState state;
        private final Level startLevel;
        private final int base;
        private final boolean counter;
        private final Runnable vanilla;
        /** A living step run here whose per-step work has not run yet. */
        boolean tailOwed;

        ConnectionItems(ServerPlayer player, PlayerStepState state, boolean counter, Runnable vanilla) {
            this.player = player;
            this.state = state;
            this.startLevel = player.level();
            this.base = state.snapshotTickCount();
            this.counter = counter;
            this.vanilla = vanilla;
        }

        /** Runs the per-step work of the last living step, if still owed: as part of that step, before any check. */
        private void payTail() {
            if (tailOwed) {
                tailOwed = false;
                livingStepTail(player);
            }
        }

        @Override
        public boolean canContinue() {
            payTail();
            return PlayerDecisions.isLiving(player) && player.level() == startLevel
                    && PlayerDecisions.ridingUnchanged(player, state);
        }

        @Override
        public void reposition() {
            payTail();
            ServerGamePacketListenerImpl connection = player.connection;
            if (connection != null) {
                FirstGoodPosition good = (FirstGoodPosition) connection;
                // The call ServerGamePacketListenerImpl.tickPlayer makes right after doTick (it also sets xo, yo, zo).
                player.absSnapTo(good.localfieldtime$firstGoodX(), good.localfieldtime$firstGoodY(),
                        good.localfieldtime$firstGoodZ(),
                        player.getYRot(), player.getXRot());
            }
        }

        @Override
        public void levelItem(int k) {
            payTail();
            PlayerItems.levelItem(player, base, k, counter);
        }

        @Override
        public void livingStep(int k, boolean vanillaCall) {
            payTail();
            if (counter) {
                player.tickCount = base + k;
            }
            vanilla.run();
            tailOwed = true;
        }
    }

    /** Whether the level path of {@code player} ran in the current server tick. */
    static boolean levelPathRan(ServerPlayer player, PlayerStepState s) {
        return s.levelPathRan(player.level().getServer().getTickCount());
    }

    /**
     * Whether vanilla's level path advanced {@code player}'s tick counter this tick: the level path ran, or the counter
     * is one above its snapshot (the entity loop incremented it but another mod cancelled {@code ServerPlayer.tick}).
     * Otherwise the counter is left alone, as vanilla leaves it.
     */
    static boolean counterAdvanced(ServerPlayer player, PlayerStepState s, boolean levelPath) {
        return levelPath || player.tickCount == s.snapshotTickCount() + 1;
    }
}
