package localtime.step.player;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * The items of a stepped player's tick for {@link PlayerStepper}: its level-path items {@code L_k} and living steps
 * {@code P_k} run in the level's extra rounds (from the players' group and the entities' group, or at its place among
 * its group's passengers), and the connection path's living simulation, which runs what the rounds left. The
 * bookkeeping of which items have run is in {@link PlayerStepState}. Server thread only.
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
     * The recheck before {@code player}'s item of round {@code round} in {@code level} (rule P6): {@code P_(round-1)}
     * in the players' group ({@code living}), {@code L_round} in the entities' group, is due and the player is alive,
     * not dying, not removed and still in {@code level}. A player that is due but fails the second part is stopped for
     * the rest of the tick.
     */
    public static boolean itemDue(ServerPlayer player, ServerLevel level, int round, boolean living) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        int tick = player.server.getTickCount();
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
     * Unit W3c, rule R5: a riding {@code player}'s turn at its place among the passengers of {@code vehicle} in round
     * {@code round} of {@code level}, in place of vanilla's {@code tickPassenger}: its {@code L_round}, then vanilla's
     * seating of it on its vehicle.
     */
    public static void stepRidingPlayer(ServerPlayer player, Entity vehicle, ServerLevel level, int round) {
        if (itemDue(player, level, round, false)) {
            runItem(player, level, round, false);
        }
        // As ServerPlayer.rideTick does around its own seating: the distance the seat moved in this step
        // counts for the riding statistics (a cart or other vehicle the server moves). A mount the client
        // moves does not move here, and its distance is credited in handleMoveVehicle.
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        vehicle.positionRider(player);
        player.checkRidingStatistics(player.getX() - x, player.getY() - y, player.getZ() - z);
    }

    /**
     * {@code player}'s item of round {@code round} in {@code level} (rule P1): {@code P_(round-1)} from the players'
     * group ({@code living}), or {@code L_round} from its slot in the entities' group.
     */
    public static void runItem(ServerPlayer player, ServerLevel level, int round, boolean living) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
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
            int tick = player.server.getTickCount();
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
     * The connection path's {@code Player.tick()} call in {@code doTick} for {@code self} with state {@code s}:
     * {@code vanilla} runs that call. Makes the decision final, records the allowance, and runs this tick's remaining
     * living steps (or none on a 0-step tick), leaving the tick counter at its snapshot value plus the steps taken.
     */
    static void onLivingCall(ServerPlayer self, PlayerStepState s, Runnable vanilla) {
        if (PlayerStepper.droppable(self, s)) {
            // No covered decision this tick: ordinary (one step), and both paths of this tick are done with the state.
            vanilla.run();
            ((StepPlayer) self).localtime$clearStepState();
            return;
        }
        int steps = PlayerDecisions.useDecision(self, s);
        PlayerAllowance.recordAllowance(self, steps);
        if (steps == 1) {
            vanilla.run();
            return;
        }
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
        // W3d: what the level's rounds left of this tick's items (normally only P_N, vanilla's own call).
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
        return s.runConnection(player.server.getTickCount(), steps, levelPath, items);
    }

    /**
     * {@code L_k} outside vanilla's level path (rule P5), in vanilla's order: the counter (S + k, if it is set at
     * all), one mining-clock call ({@code ServerPlayerGameMode.tick()}), {@code spawnInvulnerableTime--} and
     * {@code invulnerableTime--}, as {@code tickNonPassenger} and the head of {@code ServerPlayer.tick} do.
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
        ((StepPlayer) player).localtime$advanceSpawnInvulnerability();
        if (player.invulnerableTime > 0) {
            player.invulnerableTime--;
        }
    }

    /** A round's items: the living step is wrapped the way the connection tick wraps {@code doTick} (rule P4). */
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
            // What ServerGamePacketListenerImpl.tick does around doTick: firstGood := the current position (the
            // connection's firstGood is stale during the level tick: it is from the previous connection tick), old
            // position := current, the step, then back to firstGood (which a dimension change inside the step resets).
            if (connection != null) {
                connection.resetPosition();
            }
            p.xo = p.getX();
            p.yo = p.getY();
            p.zo = p.getZ();
            p.tickCount = base + k;
            ((StepPlayer) p).localtime$livingStep();
            if (connection != null) {
                FirstGoodPosition good = (FirstGoodPosition) connection;
                p.absMoveTo(good.localtime$firstGoodX(), good.localtime$firstGoodY(), good.localtime$firstGoodZ(),
                        p.getYRot(), p.getXRot());
            }
        }
    }

    /** The connection path's items: the living step is vanilla's wrapped call. */
    private static final class ConnectionItems implements PlayerStepState.Items {
        private final ServerPlayer player;
        private final PlayerStepState state;
        private final Level startLevel;
        private final int base;
        private final boolean counter;
        private final Runnable vanilla;

        ConnectionItems(ServerPlayer player, PlayerStepState state, boolean counter, Runnable vanilla) {
            this.player = player;
            this.state = state;
            this.startLevel = player.level();
            this.base = state.snapshotTickCount();
            this.counter = counter;
            this.vanilla = vanilla;
        }

        @Override
        public boolean canContinue() {
            return PlayerDecisions.isLiving(player) && player.level() == startLevel
                    && PlayerDecisions.ridingUnchanged(player, state);
        }

        @Override
        public void reposition() {
            ServerGamePacketListenerImpl connection = player.connection;
            if (connection != null) {
                FirstGoodPosition good = (FirstGoodPosition) connection;
                // The same call ServerGamePacketListenerImpl.tick makes right after doTick (it also sets xo, yo, zo).
                player.absMoveTo(good.localtime$firstGoodX(), good.localtime$firstGoodY(), good.localtime$firstGoodZ(),
                        player.getYRot(), player.getXRot());
            }
        }

        @Override
        public void levelItem(int k) {
            PlayerItems.levelItem(player, base, k, counter);
        }

        @Override
        public void livingStep(int k, boolean vanillaCall) {
            if (counter) {
                player.tickCount = base + k;
            }
            vanilla.run();
        }
    }

    /** Whether the level path of {@code player} ran in the current server tick. */
    static boolean levelPathRan(ServerPlayer player, PlayerStepState s) {
        return s.levelPathRan(player.server.getTickCount());
    }

    /**
     * Whether vanilla's level path advanced {@code player}'s tick counter in the current server tick, which has a
     * decision: the level path ran ({@code levelPath}), or the counter is one above its snapshot value (the level's
     * entity loop incremented it but {@code ServerPlayer.tick} did not run, for example because another mod cancelled
     * {@code EntityTickEvent.Pre}). If neither, the player was not ticked on the level path and the counter is left
     * alone, as vanilla leaves it.
     */
    static boolean counterAdvanced(ServerPlayer player, PlayerStepState s, boolean levelPath) {
        return levelPath || player.tickCount == s.snapshotTickCount() + 1;
    }
}
