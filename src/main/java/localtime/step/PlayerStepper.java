package localtime.step;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import localtime.mixin.ServerGamePacketListenerImplAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;

/**
 * Runs a player's server-side simulation on the player's local clock (unit W3a; Local-Time.md, page 5, "Split
 * simulation from connection work"). The hooks are in {@code localtime.mixin.ServerPlayerMixin}; the per-player state
 * is a {@link PlayerStepState} on the player itself.
 *
 * <p><b>1. One decision per player per server tick: previewed at the snapshot, committed at first use.</b>
 * {@link #beginTick} is called from {@link FieldManager}'s {@code LevelTickEvent.Pre} callback right after the level's
 * index is built (DECISIONS.md, D19). For every player in the level it resolves the index at the player's feet. For a
 * covered, eligible player it records a <em>preview</em> for this server tick: the earned step count (0 or more) and
 * the phase that would follow, from the stored phase and the field's rate ({@link localtime.clock.StepClock}), without
 * changing the stored phase. Every other player gets an ordinary decision (one step, phase dropped). The first
 * consumer of the decision in the tick ({@link #useDecision}: the level path, the head of {@code ServerPlayer.tick},
 * if it runs, otherwise the connection path) rechecks that the player is still eligible (not a passenger, carrying no
 * passengers, not a spectator, not removed, alive and not dying, and the game running normally): if so, the preview is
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
 * <p><b>Scope of this unit.</b> Only a living, unmounted player who carries no passengers is stepped. A player who
 * rides something or is ridden (any group containing a player), a spectator and a dead or dying player stay ordinary:
 * one step, phase dropped. A dead player lying in a field therefore takes vanilla's one step per server tick (its death
 * animation and removal keep vanilla's timing).
 * Mounted movement is client-driven and belongs to the next unit. While the tick-rate manager does not run normally
 * ({@code /tick freeze}, outside a {@code /tick step}), vanilla still ticks players
 * ({@code TickRateManager.isEntityFrozen} is false for every player); they are then ordinary ({@link PlayerStepState#hold})
 * and their phase is kept while a field still covers them, and dropped as soon as none does (as for entities).
 * {@code /tick sprint} only runs more server ticks, each of them normal.
 *
 * <p><b>2. The living simulation</b> (trace hook S1). The single {@code Player.tick()} call inside
 * {@code ServerPlayer.doTick} runs once per earned step (0 to N times). Everything else in {@code doTick} (map item
 * packets, health, food and experience packets, scoreboard criteria, the flying fix, the LOCATION trigger) runs exactly
 * once per server tick, also on a 0-step tick. Nothing else is replayed: not {@code doTick}, not
 * {@code ServerPlayer.tick}, not the level's {@code tickNonPassenger}, not the connection tick or any packet handler;
 * keepalive, idle kick and the movement checks keep their wall-clock and outer-tick behaviour. NeoForge's
 * {@code PlayerTickEvent.Pre}/{@code Post} fire from inside {@code Player.tick}, so they fire once per local step (N
 * times, or not at all on a 0-step tick); {@code EntityTickEvent} still fires once per server tick.
 *
 * <p>Vanilla does three pieces of per-step work for a server player on the level path, just before
 * {@code ServerPlayer.tick}, instead of inside {@code Player.tick}: {@code tickCount++} (in
 * {@code ServerLevel.tickNonPassenger}), {@code spawnInvulnerableTime--} and {@code invulnerableTime--} (in
 * {@code ServerPlayer.tick}; {@code LivingEntity.baseTick} skips the latter for server players). They follow the local
 * clock: on a 0-step tick the level path undoes the {@code tickCount} increment and skips both decrements; on an N-step
 * tick the level path does them once (vanilla) and the connection path does the timers once more before each extra
 * step, in vanilla's order (counter and timers, then the step). If the level path did not run this tick (the player is
 * not in entity-ticking range, so vanilla skips {@code ServerPlayer.tick} too, or another mod cancelled
 * {@code EntityTickEvent.Pre}) the extra steps do not do the timers either. Spawn invulnerability following local time
 * is a design decision of this unit.
 *
 * <p><b>The tick counter.</b> {@code Entity.tickCount} of a stepped player therefore counts local steps. The
 * connection path is authoritative for it: {@link #beginTick} records the counter at the snapshot (S), and if
 * vanilla's level path advanced it this tick (the level path ran, or the counter is S + 1 because the entity loop
 * incremented it but {@code ServerPlayer.tick} was cancelled) the connection path sets it to S + k before step k and
 * leaves it at S plus the steps taken (S on a 0-step tick). If vanilla did not advance it at all (the player was not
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
 * {@code absMoveTo(firstGoodX, firstGoodY, firstGoodZ, yRot, xRot)}. Before each extra step the player is put back
 * exactly there, the same call with the connection's current {@code firstGood} values, so each step's fluid, fire,
 * portal, powder snow and suffocation checks see the position vanilla's single step would have seen. Velocity and
 * flags are left as the previous step set them, as vanilla leaves them between ticks. Extra steps stop if the player
 * was removed, died (or is dying) or changed level during an earlier step; the mining clock loop on the level path
 * likewise stops after a call that left the player dead or dying. Vanilla's own death processing inside the step that
 * killed the player, and everything that runs once per tick outside the loops, are unchanged. A loop cut short by a
 * removal or level change has already had the mining clock (on the level path) and the phase (at the first use of the
 * decision) advanced for all N steps; the tick counter counts only the steps taken.
 *
 * <p><b>3. The mining clock</b> (trace hook S2). {@code ServerPlayerGameMode.tick()}, called from
 * {@code ServerPlayer.tick} on the level path, runs once per earned step (N times, or not at all). Its
 * {@code gameTicks} decides when a started break completes; a completion clears the delayed-destroy flag before
 * destroying, so repeating the call cannot break a block twice. Client-side mining progress is not changed by this unit,
 * so the crack animation a client predicts may disagree with the server for now.
 *
 * <p>Server thread only.
 */
public final class PlayerStepper {
    /** Levels whose last snapshot had a field; used only to drop phases once when a level's last field goes. */
    private static final Set<ServerLevel> ACTIVE = Collections.newSetFromMap(new WeakHashMap<>());

    private PlayerStepper() {
    }

    /**
     * Decides the steps of every player in {@code level} for the current server tick, from {@code index}, the index
     * {@link FieldManager} has just built. Must be called from {@code FieldManager}'s {@code LevelTickEvent.Pre}
     * callback, after the snapshot (D19).
     */
    public static void beginTick(ServerLevel level, FieldIndex index) {
        if (index.isEmpty()) {
            if (!ACTIVE.isEmpty() && ACTIVE.remove(level)) {
                List<ServerPlayer> players = level.players();
                for (int i = 0, n = players.size(); i < n; i++) {
                    PlayerStepState s = ((StepPlayer) players.get(i)).localtime$stepState();
                    if (s != null) {
                        s.clearPhase();
                    }
                }
            }
            return;
        }
        ACTIVE.add(level);
        int tick = level.getServer().getTickCount();
        boolean running = level.tickRateManager().runsNormally();
        List<ServerPlayer> players = level.players();
        for (int i = 0, n = players.size(); i < n; i++) {
            ServerPlayer player = players.get(i);
            StepPlayer stepPlayer = (StepPlayer) player;
            PlayerStepState s = stepPlayer.localtime$stepState();
            int rate = rateAt(player, index);
            if (s == null) {
                if (rate == 0 || !running) {
                    continue; // no state and ordinary now: nothing to record, stepsThisTick is 1
                }
                s = stepPlayer.localtime$stepStateOrCreate();
            } else if (rate == 0 && !s.decidedAt(tick)) {
                // Not covered, and no decision of this tick (made in another level before a same-tick transfer) to
                // keep: the previous tick's paths are done, so drop the state; ordinary, phase dropped, as decide(0).
                stepPlayer.localtime$clearStepState();
                continue;
            }
            if (running) {
                s.decide(tick, level, rate, player.tickCount);
            } else {
                s.hold(tick, level, rate > 0, player.tickCount);
            }
        }
    }

    /** The rate in quarters of the field covering {@code player} at its feet, or 0 if the player is ordinary. */
    private static int rateAt(ServerPlayer player, FieldIndex index) {
        if (!eligibleGroup(player)) {
            return 0;
        }
        Field field = index.resolve(player.getX(), player.getY(), player.getZ());
        return field == null ? 0 : field.rateQuarters();
    }

    /**
     * Alive (not removed, not dead or dying), not a spectator, riding nothing and carrying nothing: the players this
     * unit steps.
     */
    private static boolean eligibleGroup(ServerPlayer player) {
        return isLiving(player) && !player.isSpectator() && !player.isPassenger() && !player.isVehicle();
    }

    /**
     * Not removed and not dead or dying ({@code isAlive()} and not {@code isDeadOrDying()}). A step loop stops after a
     * step that left the player otherwise: no further step of that tick runs.
     */
    public static boolean isLiving(ServerPlayer player) {
        return player.isAlive() && !player.isDeadOrDying();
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

    /**
     * Records {@code steps}, the final allowance of the current server tick, in {@code player}'s allowance window
     * (unit W3b, rule V1). Called from the connection path once the decision is final.
     */
    public static void recordAllowance(ServerPlayer player, int steps) {
        ((StepPlayer) player).localtime$allowancesOrCreate().record(player.server.getTickCount(), steps);
    }

    /**
     * The largest step allowance {@code player} had in the current server tick and the two before it, at least 1
     * (unit W3b, rule V1): {@link #stepsThisTick} now, and what {@link #recordAllowance} kept for the two ticks before.
     */
    public static int recentAllowance(ServerPlayer player) {
        int now = stepsThisTick(player);
        AllowanceWindow window = ((StepPlayer) player).localtime$allowances();
        int recent = window == null ? 1 : window.max(player.server.getTickCount());
        return Math.max(now, recent);
    }

    /**
     * The first consumer's view of this tick's decision (the level path if it runs, otherwise the connection path):
     * resolves a pending preview (commits it if the player is still eligible, otherwise makes the tick ordinary and
     * leaves the stored phase) and returns the final number of steps.
     */
    public static int useDecision(ServerPlayer player, PlayerStepState s) {
        int tick = player.server.getTickCount();
        if (s.isPending(tick)) {
            s.resolve(tick, eligibleGroup(player) && player.serverLevel().tickRateManager().runsNormally());
        }
        return s.stepsAt(tick);
    }

    /** The player's current quarter-step phase (0 to 3); 0 when no field covers it. For later units and tests. */
    public static int phaseOf(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        return s == null ? 0 : s.phaseAt(player.server.getTickCount(), player.serverLevel());
    }

    /**
     * Head of {@code ServerPlayer.tick} (the level path), for a player with a state: records that the level path ran,
     * makes this tick's decision final ({@link #useDecision}) and, on a 0-step tick, undoes the {@code tickCount++} that {@code ServerLevel.tickNonPassenger} (or
     * {@code tickPassenger}) has just done.
     */
    public static void onLevelPath(ServerPlayer player, PlayerStepState s) {
        s.markLevelPath(player.server.getTickCount());
        if (useDecision(player, s) == 0) {
            player.tickCount--;
        }
    }

    /** Whether the level path of {@code player} ran in the current server tick. */
    public static boolean levelPathRan(ServerPlayer player, PlayerStepState s) {
        return s.levelPathRan(player.server.getTickCount());
    }

    /**
     * Whether vanilla's level path advanced {@code player}'s tick counter in the current server tick, which has a
     * decision: the level path ran ({@code levelPath}), or the counter is one above its snapshot value (the level's
     * entity loop incremented it but {@code ServerPlayer.tick} did not run, for example because another mod cancelled
     * {@code EntityTickEvent.Pre}). If neither, the player was not ticked on the level path and the counter is left
     * alone, as vanilla leaves it.
     */
    public static boolean counterAdvanced(ServerPlayer player, PlayerStepState s, boolean levelPath) {
        return levelPath || player.tickCount == s.snapshotTickCount() + 1;
    }

    /**
     * Prepares one extra step (the second or later of this tick) of the living simulation: puts the player where the
     * connection tick will put it back, and, if the level path ran this tick, does the per-step timer work vanilla does
     * on the level path (the tick counter is set by the caller). Returns false, doing nothing, if the extra step must
     * not run: the player was removed, died (or is dying) or changed level during an earlier step.
     */
    public static boolean beforeExtraStep(ServerPlayer player, Level startLevel, boolean levelPath) {
        if (!isLiving(player) || player.level() != startLevel) {
            return false;
        }
        ServerGamePacketListenerImpl connection = player.connection;
        if (connection != null) {
            ServerGamePacketListenerImplAccessor good = (ServerGamePacketListenerImplAccessor) connection;
            // The same call ServerGamePacketListenerImpl.tick makes right after doTick (it also sets xo, yo, zo).
            player.absMoveTo(good.localtime$firstGoodX(), good.localtime$firstGoodY(), good.localtime$firstGoodZ(),
                    player.getYRot(), player.getXRot());
        }
        if (levelPath) {
            ((StepPlayer) player).localtime$advanceSpawnInvulnerability();
            if (player.invulnerableTime > 0) {
                player.invulnerableTime--;
            }
        }
        return true;
    }
}
