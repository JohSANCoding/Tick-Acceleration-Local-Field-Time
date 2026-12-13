package localtime.step.player;

import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import localtime.step.LevelStepper;
import localtime.step.entity.EntityStepper;
import localtime.step.entity.RideGroup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Runs a player's server-side simulation on the player's local clock (unit W3a; Local-Time.md, page 5, "Split
 * simulation from connection work"). The hooks are in {@code localtime.mixin.player.ServerPlayerMixin}; the per-player state
 * is a {@link PlayerStepState} on the player itself.
 *
 * <p><b>1. One decision per player per server tick: previewed at the snapshot, committed at first use.</b>
 * {@link #beginTick} is called from {@link FieldManager}'s {@code LevelTickEvent.Pre} callback right after the level's
 * index is built (DECISIONS.md, D19). For every player in the level it resolves the index at the player's feet. For a
 * covered, eligible player it records a <em>preview</em> for this server tick: the earned step count (0 or more) and
 * the phase that would follow, from the stored phase and the field's rate ({@link localtime.clock.StepClock}), without
 * changing the stored phase. Every other player gets an ordinary decision (one step, phase dropped). The first
 * consumer of the decision in the tick ({@link PlayerDecisions#useDecision}: the level path, the head of {@code ServerPlayer.tick},
 * if it runs, otherwise the connection path; for a riding player its group's plan, see Scope) rechecks that the player
 * is still eligible (in a player group, not a spectator, not removed, alive and not dying, and the game running
 * normally): if so, the preview is
 * committed (the stored phase becomes the previewed one) and its steps are used; if not (a {@code /ride},
 * {@code /gamemode spectator}, a death or {@code /tick freeze} after the snapshot, for example from a command block
 * during block ticks), the player is
 * ordinary for the whole tick (one step on each path) and the stored phase is left as it was. After that first use the
 * decision is final for the tick, and both server paths of the player's tick use that same number: the level path (the
 * entity loop of the same level tick) and the connection path (after every level has ticked). The decision is keyed
 * on the server tick only: a player moved into another level between the two paths keeps it ("A target keeps its
 * assigned rate for that tick"); only its phase stays with the level it was decided in and is not carried into
 * another level. A player with no decision for the current tick (joined after the snapshot, level without a field)
 * takes 1 step. A preview that nothing uses (the player was not ticked at all) commits nothing, like an unresolved
 * entity plan. With no field in a level, {@link #beginTick} returns after an empty check (plus one set lookup when the
 * level's last field has just gone, to drop the phases there), and each hook below costs one null check of the
 * player's state.
 *
 * <p><b>Leftovers.</b> A player's state is dropped (set to {@code null}) as soon as it is not covered and nothing in the
 * tick still needs it: at the end of its connection path's living simulation in a tick without a covered decision
 * (both paths are done by then), and at a snapshot that finds it uncovered with no decision yet for that tick. A
 * decision already made this tick in another level (a same-tick dimension transfer) keeps the state. A dropped state
 * is equivalent to an ordinary decision (one step, phase 0); the next covered snapshot creates a new one.
 *
 * <p><b>Scope.</b> A living player in a <em>player group</em> is stepped (unit W3c, rule R1, {@link RideGroup}): it
 * carries no passengers and is the only player of its group, unmounted or riding. A player in a group with another
 * player, a player carrying passengers, a spectator and a dead or dying player stay ordinary: one step, phase dropped.
 * A dead player lying in a field therefore takes vanilla's one step per server tick (its death animation and removal
 * keep vanilla's timing). The field is resolved at the feet of the player's root vehicle (its own feet when unmounted;
 * Local-Time.md, page 2).
 *
 * <p><b>Mounted players (unit W3c).</b> A riding player's decision is the group's (rule R2): {@link EntityStepper} makes
 * a plan led by the player at its snapshot and commits the player's decision at the group's first visit in round one
 * ({@link PlayerDecisions#useGroupDecision}); the root and every other member take that many steps. On a 0-step tick nothing in the
 * group ticks (rule R3). Round one is vanilla's {@code tickNonPassenger(root)}, the player's {@code rideTick} included
 * ({@code L_1}, rule R4). In round r (2 to N) the group is stepped again from the root's slot; where vanilla's
 * {@code tickPassenger(vehicle, player)} would run, the player's {@code L_r} and {@code vehicle.positionRider(player)}
 * run instead (rule R5); its living steps run as for an unmounted player (rule R6). A decision that reaches its first
 * use on the player's own paths while it rides (no plan for its group) is ordinary. If the player's riding state
 * changes after the commit ({@link PlayerDecisions#ridingUnchanged}: dismounted, thrown off, boarded something, boarded by something,
 * joined by another player), its remaining items of the tick stop (rule R7; the connection path still runs vanilla's
 * own call if no living step has run yet), and the former group takes no further extra step.
 * While the tick-rate manager does not run normally
 * ({@code /tick freeze}, outside a {@code /tick step}), vanilla still ticks players
 * ({@code TickRateManager.isEntityFrozen} is false for every player); they are then ordinary ({@link PlayerStepState#hold})
 * and their phase is kept while a field still covers them, and dropped as soon as none does (as for entities).
 * {@code /tick sprint} only runs more server ticks, each of them normal.
 *
 * <p><b>2. The living simulation</b> (trace hook S1). The player's {@code Player.tick()} runs once per earned step (0 to
 * N times) in each server tick. Everything else in {@code doTick} (map item
 * packets, health, food and experience packets, scoreboard criteria, the flying fix, the LOCATION trigger) runs exactly
 * once per server tick, also on a 0-step tick. Nothing else is replayed: not {@code doTick}, not
 * {@code ServerPlayer.tick}, not the level's {@code tickNonPassenger}, not the connection tick or any packet handler;
 * keepalive, idle kick and the movement checks keep their wall-clock and outer-tick behaviour. NeoForge's
 * {@code PlayerTickEvent.Pre}/{@code Post} fire from inside {@code Player.tick}, so they fire once per local step (N
 * times, or not at all on a 0-step tick); {@code EntityTickEvent} still fires once per server tick.
 *
 * <p>Vanilla does three pieces of per-step work for a server player on the level path, just before
 * {@code ServerPlayer.tick}, instead of inside {@code Player.tick}: {@code tickCount++} (in
 * {@code ServerLevel.tickNonPassenger}), then in {@code ServerPlayer.tick} one mining-clock call
 * ({@code ServerPlayerGameMode.tick()}), {@code spawnInvulnerableTime--} and {@code invulnerableTime--}
 * ({@code LivingEntity.baseTick} skips the latter for server players). Call these four the level-path item
 * {@code L_k} of step k, and the living step {@code P_k}; vanilla's order is {@code L_1, [rest of the level tick], P_1,
 * L_2, [level tick], P_2, ...}. They follow the local clock: on a 0-step tick the level path undoes the
 * {@code tickCount} increment and skips the mining clock and both decrements.
 *
 * <p><b>Interleaving (unit W3d).</b> On an N-step tick (N >= 2) the level path does {@code L_1} (vanilla's own, at the
 * player's place in the entity loop) and gives the player two slots in its level's extra rounds
 * ({@link LevelStepper#addPlayer}): one in the first phase group ({@link PlayerRounds}), which at the very start of
 * round r (2 to N), before every other group, runs {@code P_(r-1)}; and one in the entities' group, added at that
 * moment, so at the player's place in the entity order, which runs {@code L_r} there (review fix A: an entity ticked
 * before the player in vanilla's loop sees the player's previous level-path item, one after it sees this one, as in
 * vanilla's r-th tick). {@code P_N} is vanilla's own {@code Player.tick()} call in {@code doTick}. While a
 * {@code P_(r-1)} runs, a tick it schedules is shifted for round r - 1 (rule S4, {@link LevelStepper#schedulingRound}),
 * the step it belongs to; block-entity tickers it creates still first step in round r. The living step run in a round
 * is the {@code Player.tick()} body ({@link StepPlayer#localtime$livingStep}), wrapped as the connection tick wraps
 * {@code doTick}: {@code resetPosition()} (the connection's {@code firstGood} becomes the player's current position;
 * during the level tick it would still be the previous connection tick's), the old position set to the current one,
 * the step, then {@code absMoveTo(firstGood..., yRot, xRot)}. The bookkeeping of which items have run is in
 * {@link PlayerStepState} ({@code runLiving}, {@code runLevel}, {@code runConnection}): the connection path runs
 * whatever is left, in
 * vanilla's order ({@code L_k} before {@code P_k}), with the same repositioning before each step after the first as
 * before. If the level path did not run this tick (the player is not in entity-ticking range, so vanilla skips
 * {@code ServerPlayer.tick} too, or another mod cancelled {@code EntityTickEvent.Pre}) the rounds do nothing for it and
 * all N living steps run on the connection path without any {@code L} item. A level path reached a second time in the
 * same server tick after a living step already ran in a round (a dimension change inside that step, into a level that
 * ticks later) is cancelled ({@link #onLevelPath}). Spawn invulnerability following local time is a design decision
 * of unit W3a.
 *
 * <p><b>The tick counter.</b> {@code Entity.tickCount} of a stepped player therefore counts local steps. The
 * connection path is authoritative for it: {@link #beginTick} records the counter at the snapshot (S), and if
 * vanilla's level path advanced it this tick (the level path ran, or the counter is S + 1 because the entity loop
 * incremented it but {@code ServerPlayer.tick} was cancelled) every {@code L_k} and {@code P_k} sees S + k (a round
 * sets it before each item) and the connection path leaves it at S plus the steps taken (S on a 0-step tick). If vanilla did not advance it at all (the player was not
 * ticked on the level path) it is left alone, as vanilla leaves it. Between the snapshot and the connection tick the
 * only writers of a player's counter in vanilla and NeoForge are {@code ServerLevel.tickNonPassenger} and
 * {@code tickPassenger}. The undo at the head of {@code ServerPlayer.tick} stays, so the level path itself sees the
 * right value on a 0-step tick. Every check inside the simulation ({@code tickCount % 40} freeze damage,
 * {@code % 20}/{@code % 10} peaceful regeneration, {@code % 20} combat recheck, the 100-step {@code lastHurtByMob}
 * expiry) sees a counter that advances once per local step, at every rate. Readers outside the simulation that run on
 * the level path or once per step see the same local counter: the LEVITATION trigger, the level-up sound throttle,
 * {@code periodic_tick} entity predicates. Other mods' {@code tickCount % N} checks in tick-event handlers
 * ({@code EntityTickEvent}, {@code PlayerTickEvent}) also see the local counter, and one that runs once per server
 * tick can therefore alias at whole-number rates. The one vanilla poll that reads the counter once per server tick
 * after all the steps, the LOCATION advancement trigger in {@code doTick} ({@code tickCount % 20 == 0}), is not
 * simulation and stays on the server's clock: in a tick whose decision was made for a covered player it tests the
 * server's tick count, so it fires once every 20 server ticks at every rate. In every other tick (outside every field,
 * no field in the level, dead) it reads the player's own counter, as vanilla does.
 *
 * <p><b>Position between steps.</b> A server player's {@code Player.tick} moves the player
 * ({@code LivingEntity.aiStep} → {@code travel} → {@code move}, since {@code isControlledByLocalInstance} is true on
 * the server); the connection tick discards that move afterwards with
 * {@code absMoveTo(firstGoodX, firstGoodY, firstGoodZ, yRot, xRot)}. Every living step starts from the position
 * vanilla's single step would have started from (see Interleaving for the steps in rounds; on the connection path the
 * player is put back with that same call before each step after the first), so each step's fluid, fire, portal,
 * powder snow and suffocation checks see the position vanilla's step would have seen, and the entities of each round
 * see the player where vanilla's entities would. Velocity and flags are left as the previous step set them, as vanilla
 * leaves them between ticks.
 *
 * <p><b>Stops.</b> If the player was removed, died (or began dying) or changed level during any item, no further item
 * of that tick runs, in the rounds or on the connection path; the connection path then runs vanilla's own call only
 * if no living step has run yet in the tick (as before W3d, where the first step always ran). Vanilla's own death
 * processing inside the step that killed the player, and everything that runs once per tick outside the items, are
 * unchanged. The phase was advanced for all N steps at the first use of the decision; the tick counter counts only the
 * steps taken.
 *
 * <p><b>3. The mining clock</b> (trace hook S2). {@code ServerPlayerGameMode.tick()} runs once per earned step (N
 * times, or not at all): once on the level path ({@code L_1}) and once in each further {@code L_k}. Its
 * {@code gameTicks} decides when a started break completes; a completion clears the delayed-destroy flag before
 * destroying, so repeating the call cannot break a block twice. While a covered decision exists, the progress of a
 * break is accumulated per call ({@link MiningProgress}, unit W3d) instead of priced from {@code gameTicks} at the
 * current speed. Client-side mining progress is not changed, so the crack animation a client predicts may disagree
 * with the server.
 *
 * <p><b>Known limits</b> (accepted, rare in ordinary play):
 * <ul>
 * <li>A teleport or level change of the player between two rounds (a command, a portal inside a living step) stops it:
 * the remaining steps of that tick are lost.</li>
 * <li>A STOP after an ABORT on the same block, and an instant-mine START while another break is active, use vanilla's
 * progress.</li>
 * <li>{@code /tick freeze} in the middle of the extra rounds does not stop a player's remaining items of that tick.</li>
 * <li>Other mods' wraps of the {@code Player.tick()} call in {@code doTick} see only the last living step; the steps
 * in rounds run the method body directly, so {@code PlayerTickEvent} fires during the level tick for them.</li>
 * <li>{@code wardenSpawnTracker.tick()} stays once per server tick.</li>
 * <li>A player whose own field earns N steps, standing among targets of a faster field (two players' fields), still
 * takes {@code P_N} on the connection path, after that faster field's later rounds.</li>
 * </ul>
 *
 * <p>Server thread only.
 */
public final class PlayerStepper {
    /** Test hook: told of every level-path item {@code L_k} (k >= 2) run outside vanilla's level path. */
    @FunctionalInterface
    public interface LevelItemObserver {
        /** {@code L_k} of {@code player} is about to run. */
        void levelItem(ServerPlayer player, int k);
    }

    private PlayerStepper() {
    }

    /** Sets (or, with {@code null}, removes) the test observer of level-path items. Server thread only. */
    public static void setLevelItemObserver(LevelItemObserver observer) {
        PlayerItems.setLevelItemObserver(observer);
    }

    /**
     * Decides the steps of every player in {@code level} for the current server tick, from {@code index}, the index
     * {@link FieldManager} has just built. Must be called from {@code FieldManager}'s {@code LevelTickEvent.Pre}
     * callback, after the snapshot (D19).
     */
    public static void beginTick(ServerLevel level, FieldIndex index) {
        PlayerDecisions.beginTick(level, index);
    }

    /**
     * Whether the connection path may drop {@code player}'s state {@code s} once its living simulation of the current
     * tick has run: the tick has no decision made for a covered player. The level path has run by then (every level
     * ticks before the connections) and no level takes another snapshot this tick; a later decision recreates it.
     */
    public static boolean droppable(ServerPlayer player, PlayerStepState s) {
        return !s.coveredAt(player.server.getTickCount());
    }

    /** Whether the location poll of {@code player} with state {@code s} uses the server's clock this tick. */
    public static boolean pollsOnServerClock(ServerPlayer player, PlayerStepState s) {
        return s.coveredAt(player.server.getTickCount());
    }

    /**
     * The number of simulation steps {@code player} takes in the current server tick: 0 or more while a field covered
     * it at the snapshot of this tick, otherwise 1, wherever it now is. Before the decision's first use in this tick
     * this is the preview, which that first use reduces to 1 if the player is no longer eligible; afterwards it is
     * final. For later units (client sync, movement validation).
     */
    public static int stepsThisTick(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        return s == null ? 1 : s.stepsAt(player.server.getTickCount());
    }

    /** The player's current quarter-step phase (0 to 3); 0 when no field covers it. For later units and tests. */
    public static int phaseOf(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        return s == null ? 0 : s.phaseAt(player.server.getTickCount(), player.serverLevel());
    }

    /**
     * Head of {@code ServerPlayer.tick} (the level path), for a player with a state: makes this tick's decision final
     * ({@link PlayerDecisions#useDecision}), records that the level path ran, on a 0-step tick undoes the
     * {@code tickCount++} that {@code ServerLevel.tickNonPassenger} (or {@code tickPassenger}) has just done, and on an
     * N-step tick (N >= 2) gives the player its slot in the level's extra rounds (rule P7).
     *
     * <p>Returns false if {@code ServerPlayer.tick} must not run: a second level path in the same server tick after a
     * living step already ran in a round (the player changed level during that step, into a level that ticks later).
     * Vanilla never runs a player's level path twice in a tick for that reason, because its living step runs after
     * every level has ticked; the counter increment of that second visit is undone.
     */
    public static boolean onLevelPath(ServerPlayer player, PlayerStepState s) {
        int tick = player.server.getTickCount();
        if (s.levelPathRepeats(tick)) {
            player.tickCount--;
            return false;
        }
        int steps = PlayerDecisions.useDecision(player, s);
        s.markLevelPath(tick);
        if (steps == 0) {
            player.tickCount--;
        } else if (steps >= 2) {
            LevelStepper.addPlayer(player, steps);
        }
        return true;
    }

    /**
     * Whether {@code player}'s mining is tracked step by step now (unit W3d, rule M1): its state has a decision made for
     * a covered player in the current server tick (between two ticks: in the last one).
     */
    public static boolean coveredThisTick(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        return s != null && s.coveredAt(player.server.getTickCount());
    }

    /**
     * The connection path's {@code Player.tick()} call in {@code doTick} for {@code self} with state {@code s}:
     * {@code vanilla} runs that call. Makes the decision final, records the allowance, and runs this tick's remaining
     * living steps (or none on a 0-step tick), leaving the tick counter at its snapshot value plus the steps taken
     * ({@link PlayerItems#onLivingCall}).
     */
    public static void onLivingCall(ServerPlayer self, PlayerStepState s, Runnable vanilla) {
        PlayerItems.onLivingCall(self, s, vanilla);
    }
}
