package localtime.step.player;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.entity.EntityRideGroups;
import localtime.step.entity.EntityStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The players' decisions of {@link PlayerStepper}: one per player per server tick, previewed at the snapshot from the
 * field at the feet of the player's root vehicle and committed at first use (by the player's own paths, or by its
 * group's plan in {@link EntityStepper} for a riding player), with the eligibility and ride rules they are checked
 * against. The decision itself is kept in the player's {@link PlayerStepState}. Server thread only.
 */
public final class PlayerDecisions {
    /** Levels whose last snapshot had a field; used only to drop phases once when a level's last field goes. */
    private static final Set<ServerLevel> ACTIVE = Collections.newSetFromMap(new WeakHashMap<>());

    private PlayerDecisions() {
    }

    /** The body of {@link PlayerStepper#beginTick}. */
    static void beginTick(ServerLevel level, FieldIndex index) {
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

    /**
     * The rate in quarters of the field covering {@code player}'s group at the feet of its root vehicle (the player's
     * own feet when unmounted; Local-Time.md, page 2: "Use the root vehicle's position and rate for a mounted group"),
     * or 0 if the player is ordinary.
     */
    private static int rateAt(ServerPlayer player, FieldIndex index) {
        if (!eligibleGroup(player)) {
            return 0;
        }
        Entity root = player.getRootVehicle();
        Field field = index.resolve(root.getX(), root.getY(), root.getZ());
        return field == null ? 0 : field.rateQuarters();
    }

    /**
     * Alive (not removed, not dead or dying), not a spectator, and in a player group (unit W3c, rule R1: carrying
     * nothing and the only player of its group, mounted or not): the players that are stepped.
     */
    private static boolean eligibleGroup(ServerPlayer player) {
        return isLiving(player) && !player.isSpectator() && EntityRideGroups.soloPlayer(player);
    }

    /**
     * Unit W3c: the player of the group whose root vehicle is {@code root} if that group is a player group whose
     * player is eligible ({@link #eligibleGroup}) and rides (is not the root itself); otherwise {@code null}. The
     * snapshot of {@link EntityStepper} makes a plan led by that player.
     */
    public static ServerPlayer soloRiderOf(Entity root) {
        return EntityRideGroups.soloPlayerOf(root) instanceof ServerPlayer p && p != root && eligibleGroup(p) ? p : null;
    }

    /**
     * Unit W3c, rule R7: whether {@code player}'s riding state is still the one its decision was committed with: the
     * same vehicle (none when unmounted), the same root vehicle, still a player group. A player who dismounted, was
     * thrown off, boarded something, was boarded or was joined by another player in its group has changed.
     */
    static boolean ridingUnchanged(ServerPlayer player, PlayerStepState s) {
        Entity vehicle = player.getVehicle();
        if (vehicle != s.seat()) {
            return false;
        }
        if (vehicle == null) {
            return !player.isVehicle();
        }
        return player.getRootVehicle() == s.seatRoot() && EntityRideGroups.soloPlayer(player);
    }

    /**
     * Not removed and not dead or dying ({@code isAlive()} and not {@code isDeadOrDying()}). A step loop stops after a
     * step that left the player otherwise: no further step of that tick runs.
     */
    static boolean isLiving(ServerPlayer player) {
        return player.isAlive() && !player.isDeadOrDying();
    }

    /**
     * The first consumer's view of this tick's decision (the level path if it runs, otherwise the connection path):
     * resolves a pending preview (commits it if the player is still eligible, otherwise makes the tick ordinary and
     * leaves the stored phase) and returns the final number of steps.
     */
    static int useDecision(ServerPlayer player, PlayerStepState s) {
        int tick = player.server.getTickCount();
        if (s.isPending(tick)) {
            // A riding player's decision is committed only by its group's plan (useGroupDecision), at the group's first
            // visit in round one; reached here first (no plan for its group: it boarded after the snapshot, or the
            // root was not ticked) it is ordinary.
            s.resolve(tick, eligibleGroup(player) && !player.isPassenger()
                    && player.serverLevel().tickRateManager().runsNormally(), null, player);
        }
        return s.stepsAt(tick);
    }

    /**
     * Unit W3c, rule R2: the first use of a riding {@code player}'s decision by its group's plan, at the group's first
     * visit in round one's entity loop (before the root's vanilla tick). Commits the preview if the player is still
     * eligible and rides (recording its seat, rule R7), otherwise makes the tick ordinary; returns the final steps.
     */
    public static int useGroupDecision(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        if (s == null) {
            return 1;
        }
        int tick = player.server.getTickCount();
        if (s.isPending(tick)) {
            s.resolve(tick, eligibleGroup(player) && player.isPassenger()
                    && player.serverLevel().tickRateManager().runsNormally(), player.getVehicle(),
                    player.getRootVehicle());
        }
        return s.stepsAt(tick);
    }

    /**
     * Unit W3c, rule R7: whether {@code player}, whose group's plan has {@code root} as its root, still rides that
     * group as committed: it has a state, is alive and not dying, is in {@code level}, its riding state is unchanged
     * ({@link #ridingUnchanged}) and its root vehicle is {@code root}.
     */
    public static boolean ridesAsCommitted(ServerPlayer player, Entity root, ServerLevel level) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        return s != null && isLiving(player) && player.level() == level && player.getRootVehicle() == root
                && ridingUnchanged(player, s);
    }

    /** Unit W3c, rule R7: stops {@code player}'s remaining items of the current tick (rounds and connection path). */
    public static void stopItems(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localtime$stepState();
        if (s != null) {
            s.stop(player.server.getTickCount());
        }
    }
}
