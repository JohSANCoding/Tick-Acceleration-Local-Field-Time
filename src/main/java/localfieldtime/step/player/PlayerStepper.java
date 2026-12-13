package localfieldtime.step.player;

import localfieldtime.field.FieldIndex;
import localfieldtime.field.FieldManager;
import localfieldtime.step.LevelStepper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The entry points of player stepping, called by {@code ServerPlayerMixin}. A player alone in its ride group and
 * covered by a field gets one decision per server tick (previewed at the snapshot, committed at first use); its tick is
 * split into level-path work (tick counter, mining clock, hurt-immunity timer) and the living step
 * ({@code Player.tick()} and the food and statistics work after it), each run once per earned step, interleaved with
 * the level's rounds. Per-player state is a {@link PlayerStepState} on the player. Server thread only. See
 * ARCHITECTURE.md, sections 2 and 3.
 */
public final class PlayerStepper {
    /** Test hook: told of every level-path step k (k >= 2) run outside vanilla's level path. */
    @FunctionalInterface
    public interface LevelItemObserver {
        /** Level-path step {@code k} of {@code player} is about to run. */
        void levelItem(ServerPlayer player, int k);
    }

    private PlayerStepper() {
    }

    /** Sets (or, with {@code null}, removes) the test observer of level-path items. Server thread only. */
    public static void setLevelItemObserver(LevelItemObserver observer) {
        PlayerItems.setLevelItemObserver(observer);
    }

    /**
     * Previews the steps of every player in {@code level} for this server tick from the index {@link FieldManager} has
     * just built, in its {@code LevelTickEvent.Pre} callback.
     */
    public static void beginTick(ServerLevel level, FieldIndex index) {
        PlayerDecisions.beginTick(level, index);
    }

    /**
     * Whether the connection path may drop {@code player}'s state once its living steps have run: no covered decision
     * this tick. Every level has ticked by then, so nothing else this tick needs the state.
     */
    public static boolean droppable(ServerPlayer player, PlayerStepState s) {
        return !s.coveredAt(player.level().getServer().getTickCount());
    }

    /** Whether the location advancement poll of {@code player} uses the server's tick count this tick. */
    public static boolean pollsOnServerClock(ServerPlayer player, PlayerStepState s) {
        return s.coveredAt(player.level().getServer().getTickCount());
    }

    /**
     * The steps {@code player} takes this server tick: 0 or more if a field covered it at the snapshot, otherwise 1.
     * Before the decision's first use this is the preview, which that use may reduce to 1.
     */
    public static int stepsThisTick(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        return s == null ? 1 : s.stepsAt(player.level().getServer().getTickCount());
    }

    /** The player's current quarter-step phase (0 to 3); 0 when no field covers it. */
    public static int phaseOf(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        return s == null ? 0 : s.phaseAt(player.level().getServer().getTickCount(), player.level());
    }

    /**
     * Head of {@code ServerPlayer.tick} (the level path): makes this tick's decision final, undoes the level's
     * {@code tickCount++} on a 0-step tick, and on a tick of two or more steps gives the player its extra-round slots.
     *
     * <p>Returns false if {@code ServerPlayer.tick} must not run: a second level path in one server tick after a living
     * step already ran in a round (a level change inside that step). Vanilla cannot do that, as its living step runs
     * after every level has ticked.
     */
    public static boolean onLevelPath(ServerPlayer player, PlayerStepState s) {
        int tick = player.level().getServer().getTickCount();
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
     * Whether {@code player}'s mining is tracked step by step now: it has a covered decision in the current server tick
     * (between two ticks: in the last one).
     */
    public static boolean coveredThisTick(ServerPlayer player) {
        PlayerStepState s = ((StepPlayer) player).localfieldtime$stepState();
        return s != null && s.coveredAt(player.level().getServer().getTickCount());
    }

    /**
     * The connection path's {@code Player.tick()} call in {@code doTick}, which {@code vanilla} runs: makes the
     * decision final and runs this tick's remaining steps (none on a 0-step tick).
     */
    public static void onLivingCall(ServerPlayer self, PlayerStepState s, Runnable vanilla) {
        PlayerItems.onLivingCall(self, s, vanilla);
    }
}
