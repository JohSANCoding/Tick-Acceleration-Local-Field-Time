package localfieldtime.step.player;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.step.entity.EntityRideGroups;
import localfieldtime.step.entity.EntityStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The players' decisions: one per player per server tick, previewed at the snapshot from the field at the feet of the
 * player's root vehicle and committed at first use (by the player's own paths, or by its group's plan in
 * {@link EntityStepper} for a riding player), with the eligibility and ride rules they are checked against. A player
 * that fails the recheck at first use is ordinary for the tick and keeps its phase. Server thread only.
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
                    PlayerStepState s = ((StepPlayer) players.get(i)).localfieldtime$stepState();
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
            PlayerStepState s = stepPlayer.localfieldtime$stepState();
            int rate = rateAt(player, index);
            if (s == null) {
                if (rate == 0 || !running) {
                    continue; // no state and ordinary now: nothing to record, stepsThisTick is 1
                }
                s = stepPlayer.localfieldtime$stepStateOrCreate();
            } else if (rate == 0 && !s.decidedAt(tick)) {
                // Not covered, and no decision of this tick (made in another level before a same-tick transfer) to
                // keep: the previous tick's paths are done, so drop the state; ordinary, phase dropped, as decide(0).
                stepPlayer.localfieldtime$clearStepState();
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
     * The rate in quarters of the field at the feet of {@code player}'s root vehicle (its own feet when unmounted), or
     * 0 if the player is ordinary.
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
     * The players that are stepped: alive, not a spectator, carrying nothing and the only player of their group. A dead
     * player keeps vanilla's timing.
     */
    private static boolean eligibleGroup(ServerPlayer player) {
        return isLiving(player) && !player.isSpectator() && EntityRideGroups.soloPlayer(player);
    }

    /**
     * The eligible player riding the group whose root vehicle is {@code root}, if that group is a player group;
     * otherwise {@code null}. {@link EntityStepper}'s snapshot makes a plan led by that player.
     */
    public static ServerPlayer soloRiderOf(Entity root) {
        return EntityRideGroups.soloPlayerOf(root) instanceof ServerPlayer p && p != root && eligibleGroup(p) ? p : null;
    }

    /**
     * Whether {@code player}'s riding state is still the one its decision was committed with: the same vehicle (none
     * when unmounted), the same root vehicle, still a player group.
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

    /** Not removed and not dead or dying. A step that leaves the player otherwise ends its steps for the tick. */
    static boolean isLiving(ServerPlayer player) {
        return player.isAlive() && !player.isDeadOrDying();
    }

    /**
     * The first consumer's view of this tick's decision (the level path if it runs, otherwise the connection path):
     * resolves a pending preview (commits it if the player is still eligible, otherwise makes the tick ordinary and
     * leaves the stored phase) and returns the final number of steps.
     */
    static int useDecision(ServerPlayer player, PlayerStepState s) {
        int tick = player.level().getServer().getTickCount();
        if (s.isPending(tick)) {
            // A riding player's decision is committed only by its group's plan (useGroupDecision), at the group's first
            // visit in round one; reached here first (no plan for its group: it boarded after the snapshot, or the
            // root was not ticked) it is ordinary.
            s.resolve(tick, eligibleGroup(player) && !player.isPassenger()
                    && player.level().tickRateManager().runsNormally(), null, player);
        }
        return s.stepsAt(tick);
    }

    /**
     * The first use of a riding {@code player}'s decision by its group's plan, before the root's vanilla tick: commits
     * the preview (recording the seat) if the player is still eligible and rides, otherwise makes the tick ordinary.
     */
    public static int useGroupDecision(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        if (s == null) {
            return 1;
        }
        int tick = player.level().getServer().getTickCount();
        if (s.isPending(tick)) {
            s.resolve(tick, eligibleGroup(player) && player.isPassenger()
                    && player.level().tickRateManager().runsNormally(), player.getVehicle(),
                    player.getRootVehicle());
        }
        return s.stepsAt(tick);
    }

    /** Whether {@code player} still rides the group with root {@code root} in {@code level} as committed, alive. */
    public static boolean ridesAsCommitted(ServerPlayer player, Entity root, ServerLevel level) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        return s != null && isLiving(player) && player.level() == level && player.getRootVehicle() == root
                && ridingUnchanged(player, s);
    }

    /** Stops {@code player}'s remaining items of the current tick (rounds and connection path). */
    public static void stopItems(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        if (s != null) {
            s.stop(player.level().getServer().getTickCount());
        }
    }
}
