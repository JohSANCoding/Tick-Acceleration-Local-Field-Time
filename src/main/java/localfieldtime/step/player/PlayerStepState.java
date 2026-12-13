package localfieldtime.step.player;

import localfieldtime.rate.StepClock;

/**
 * The step bookkeeping of one player: stored phase, this server tick's decision (a preview until first use, then
 * final) and which of its items have run. Step k is two items, {@code L_k} (level-path work) and {@code P_k} (the
 * living step), run in vanilla's order {@code L_1, P_1, L_2, ...} across the rounds and the connection path. A phase is
 * carried only from a decision in the previous tick in the same level. Pure: a level is an opaque identity token.
 */
public final class PlayerStepState {
    /** "No tick" (ticks are server tick counts; a real tick of this value would cost at most one step). */
    static final int NEVER = Integer.MIN_VALUE;

    /** The stored (committed) phase. */
    private int phase;
    /** Steps of the decision: the preview while {@link #pending}, the final count afterwards. */
    private int steps = 1;
    /** The phase that follows a commit of the pending preview. */
    private int previewPhase;
    /** Whether the decision of {@link #decidedTick} is a preview not yet used. */
    private boolean pending;
    /** Whether the decision of {@link #decidedTick} was made for a covered player (see {@link #coveredAt}). */
    private boolean covered;
    private int decidedTick = NEVER;
    private Object decidedIn;
    private int snapshotTickCount;
    private int levelPathTick = NEVER;
    /** Set by the connection path just before vanilla's per-step work in {@code doTick}; see {@link #vanillaTail}. */
    private boolean vanillaTail = true;
    /** The tick of {@link #livingDone}, {@link #levelDone} and {@link #stopped}. */
    private int progressTick = NEVER;
    /** Living steps run so far in {@link #progressTick}. */
    private int livingDone;
    /** Level-path items run so far in {@link #progressTick}. */
    private int levelDone;
    /** Whether a stop ended the items of {@link #progressTick}. */
    private boolean stopped;
    /** The player's vehicle at the latest commit ({@code null}: unmounted). */
    private Object seat;
    /** The player's root vehicle at the latest commit. */
    private Object seatRoot;

    /**
     * Decides the steps of tick {@code tick} in {@code level}: a preview for a field of {@code rateQuarters} when that
     * is positive, ordinary (one step, phase dropped) when it is 0. {@code tickCount} is the player's counter at the
     * snapshot. Returns false, and changes nothing, if a decision for {@code tick} already exists, so a player seen by
     * a second level's snapshot in the same tick keeps the first decision.
     *
     * @throws IllegalArgumentException if {@code rateQuarters} is negative
     */
    public boolean decide(int tick, Object level, int rateQuarters, int tickCount) {
        if (rateQuarters < 0) {
            throw new IllegalArgumentException("rate in quarters must not be negative: " + rateQuarters);
        }
        if (decidedTick == tick) {
            return false;
        }
        if (rateQuarters == 0 || !carriesPhase(tick, level)) {
            phase = 0;
        }
        if (rateQuarters == 0) {
            steps = 1;
            pending = false;
        } else {
            steps = StepClock.steps(phase, rateQuarters);
            previewPhase = StepClock.nextPhase(phase, rateQuarters);
            pending = true;
        }
        this.covered = rateQuarters > 0;
        record(tick, level, tickCount);
        return true;
    }

    /**
     * Records an ordinary tick (one step, final at once) for a tick in which the tick-rate manager is not running
     * normally. The phase is kept only if the player is {@code covered} (a field covers it and it is eligible) and the
     * phase would have been carried into a decision now; otherwise it is dropped. Returns false, and changes nothing,
     * if a decision for {@code tick} already exists.
     */
    public boolean hold(int tick, Object level, boolean covered, int tickCount) {
        if (decidedTick == tick) {
            return false;
        }
        if (!covered || !carriesPhase(tick, level)) {
            phase = 0;
        }
        steps = 1;
        pending = false;
        this.covered = covered;
        record(tick, level, tickCount);
        return true;
    }

    /**
     * Whether tick {@code tick} has a decision made for a covered player: a {@link #decide} with a positive rate
     * (whether its preview is later committed or made ordinary at first use) or a {@link #hold} while covered. False
     * for an ordinary decision and for a tick without a decision.
     */
    public boolean coveredAt(int tick) {
        return decidedTick == tick && covered;
    }

    private void record(int tick, Object level, int tickCount) {
        decidedTick = tick;
        decidedIn = level;
        snapshotTickCount = tickCount;
    }

    private boolean carriesPhase(int tick, Object level) {
        return decidedIn == level && decidedTick == tick - 1;
    }

    /** Whether tick {@code tick} has a decision that is still a preview (not yet used). */
    public boolean isPending(int tick) {
        return pending && decidedTick == tick;
    }

    /**
     * The first use of tick {@code tick}'s decision: if it is a preview, commits it when {@code eligible} (the stored
     * phase becomes the previewed phase, the previewed steps become final) and otherwise makes the tick ordinary (one
     * step, stored phase unchanged). Does nothing if the decision is already final or {@code tick} has none.
     */
    public void resolve(int tick, boolean eligible) {
        resolve(tick, eligible, null, null);
    }

    /**
     * As {@link #resolve(int, boolean)}; a commit also records where the player sat: {@code seat}, its vehicle
     * ({@code null} when unmounted), and {@code seatRoot}, its root vehicle (the player itself when unmounted).
     */
    public void resolve(int tick, boolean eligible, Object seat, Object seatRoot) {
        if (!isPending(tick)) {
            return;
        }
        pending = false;
        if (eligible) {
            phase = previewPhase;
            this.seat = seat;
            this.seatRoot = seatRoot;
        } else {
            steps = 1;
        }
    }

    /** The vehicle the player rode when its latest decision was committed ({@code null}: unmounted). */
    public Object seat() {
        return seat;
    }

    /** The root vehicle of the player's group when its latest decision was committed. */
    public Object seatRoot() {
        return seatRoot;
    }

    /** Drops the phase (for example when the player's level no longer has any field). */
    public void clearPhase() {
        phase = 0;
    }

    /**
     * Steps the player takes in tick {@code tick}, in whatever level it now is: the decision for that tick (the preview
     * until it is used, then the final count), otherwise 1.
     */
    public int stepsAt(int tick) {
        return decidedTick == tick ? steps : 1;
    }

    public boolean decidedAt(int tick) {
        return decidedTick == tick;
    }

    /** The player's {@code tickCount} at the snapshot of the latest decision, from which the counter is set exactly. */
    public int snapshotTickCount() {
        return snapshotTickCount;
    }

    /**
     * The stored phase (0 to 3) of the player in {@code level} during tick {@code tick}: the phase left by this tick's
     * decision once committed, or, before that, by the previous tick's; 0 if the latest decision was made in another
     * level or is older than the previous tick.
     */
    public int phaseAt(int tick, Object level) {
        return decidedIn == level && (decidedTick == tick || decidedTick == tick - 1) ? phase : 0;
    }

    /**
     * Records that the player's level-path tick ran in tick {@code tick}, after the decision's first use: {@code L_1}
     * is done (none on a 0-step tick) and no living step has run yet. Without it the connection path runs no {@code L}.
     */
    public void markLevelPath(int tick) {
        levelPathTick = tick;
        progressTick = tick;
        livingDone = 0;
        levelDone = Math.min(1, Math.max(0, stepsAt(tick)));
        stopped = false;
    }

    /** Whether the player's level-path tick ran in tick {@code tick}. */
    public boolean levelPathRan(int tick) {
        return levelPathTick == tick;
    }

    // ----------------------------------------------------------------------------------------------------------------
    // Items run in a tick

    /**
     * The work of one local step, supplied by the Minecraft side: {@code L_k} is the tick counter, the mining clock and
     * the hurt-immunity timer; {@code P_k} is {@code Player.tick()} and the per-step work {@code doTick} runs after it.
     */
    public interface Items {
        /** Whether a further item may run now (the player is alive, not dying, not removed, in the right level). */
        boolean canContinue();

        /** Before a living step on the connection path that is not vanilla's own call: put the player back. */
        void reposition();

        /** Runs {@code L_k}. */
        void levelItem(int k);

        /** Runs {@code P_k}; {@code vanillaCall} if it is vanilla's own call in {@code doTick}. */
        void livingStep(int k, boolean vanillaCall);
    }

    private void progress(int tick) {
        if (progressTick != tick) {
            progressTick = tick;
            livingDone = 0;
            levelDone = 0;
            stopped = false;
        }
    }

    /** Living steps ({@code P} items) already run in tick {@code tick}. */
    public int livingStepsDone(int tick) {
        return progressTick == tick ? livingDone : 0;
    }

    /** {@code L} items (the level path's own {@code L_1} included) already run in tick {@code tick}. */
    public int levelItemsDone(int tick) {
        return progressTick == tick ? levelDone : 0;
    }

    /** Whether a stop (removed, dead or dying, another level) ended this player's items in tick {@code tick}. */
    public boolean stoppedAt(int tick) {
        return progressTick == tick && stopped;
    }

    /** Records a stop in tick {@code tick}: nothing further runs, except vanilla's own call if no living step ran. */
    public void stop(int tick) {
        progress(tick);
        stopped = true;
    }

    /** Whether round {@code round} (2 or more) of tick {@code tick} can still run items for this player at all. */
    private boolean roundOpen(int tick, int round) {
        return round >= 2 && decidedTick == tick && !pending && round <= steps && levelPathTick == tick
                && progressTick == tick && !stopped && levelDone == round - 1;
    }

    /**
     * Whether {@code P_(round-1)}, the living step at the start of round {@code round} (2 or more) of tick
     * {@code tick}, is due: the tick's final decision has at least {@code round} steps, the level path ran, every
     * earlier item ran ({@code L_1} to {@code L_(round-1)}, {@code P_1} to {@code P_(round-2)}) and there was no stop.
     */
    public boolean livingDue(int tick, int round) {
        return roundOpen(tick, round) && livingDone == round - 2;
    }

    /**
     * Whether {@code L_round}, the level-path item of round {@code round} (2 or more) of tick {@code tick}, is due: as
     * {@link #livingDue}, and {@code P_(round-1)} has run.
     */
    public boolean levelDue(int tick, int round) {
        return roundOpen(tick, round) && livingDone == round - 1;
    }

    /**
     * Runs {@code P_(round-1)} from the players' group at the start of round {@code round}, if due and
     * {@link Items#canContinue} holds; a stop is recorded if it fails before or after. False if stopped or not due.
     */
    public boolean runLiving(int tick, int round, Items items) {
        if (!livingDue(tick, round)) {
            return false;
        }
        if (!items.canContinue()) {
            stopped = true;
            return false;
        }
        items.livingStep(round - 1, false);
        livingDone = round - 1;
        if (!items.canContinue()) {
            stopped = true;
            return false;
        }
        return true;
    }

    /**
     * Runs {@code L_round} from the player's slot in the entities' group (its place in the entity order), with the same
     * checks as {@link #runLiving}.
     */
    public boolean runLevel(int tick, int round, Items items) {
        if (!levelDue(tick, round)) {
            return false;
        }
        if (!items.canContinue()) {
            stopped = true;
            return false;
        }
        items.levelItem(round);
        levelDone = round;
        if (!items.canContinue()) {
            stopped = true;
            return false;
        }
        return true;
    }

    /**
     * The connection path of tick {@code tick} for a decision of {@code steps} (1 or more) steps: runs what is left of
     * {@code P_1 .. P_steps}, each preceded by the {@code L} item of the same step if the level path ran
     * ({@code levelPath}) and that item has not run yet. The first living step run here is vanilla's own call and runs
     * unconditionally; every later one only while {@link Items#canContinue} holds, after {@link Items#reposition}.
     * After a stop, nothing runs, except vanilla's own call if no living step has run yet in the tick.
     *
     * @return the living steps taken in the tick, in total (rounds included)
     */
    public int runConnection(int tick, int steps, boolean levelPath, Items items) {
        progress(tick);
        if (steps <= 0) {
            return livingDone;
        }
        if (stopped) {
            if (livingDone == 0) {
                items.livingStep(1, true);
                livingDone = 1;
            }
            return livingDone;
        }
        int first = livingDone + 1;
        for (int k = first; k <= steps; k++) {
            if (k != first) {
                if (!items.canContinue()) {
                    stopped = true;
                    break;
                }
                items.reposition();
            }
            if (levelPath && k > levelDone) {
                items.levelItem(k);
                levelDone = k;
                if (k != first && !items.canContinue()) {
                    stopped = true;
                    break;
                }
            }
            items.livingStep(k, k == first);
            livingDone = k;
        }
        return livingDone;
    }

    /**
     * Whether a level-path tick reached in tick {@code tick} would be a second one: the level path already ran and a
     * living step already ran in the tick. Asked during the level ticks, where that living step can only have run in
     * a round (the player changed level during it, into a level that ticks later).
     */
    public boolean levelPathRepeats(int tick) {
        return levelPathTick == tick && livingStepsDone(tick) > 0;
    }

    /**
     * Records whether the per-step work {@code doTick} runs right after its {@code Player.tick()} call (food, play
     * statistics) belongs to a living step of this call: false when the call ran no living step.
     */
    public void setVanillaTail(boolean runs) {
        vanillaTail = runs;
    }

    /** Whether vanilla's per-step work after the current {@code doTick}'s {@code Player.tick()} call runs. */
    public boolean vanillaTail() {
        return vanillaTail;
    }

    @Override
    public String toString() {
        return "PlayerStepState[phase=" + phase + ", steps=" + steps + (pending ? " (preview, then phase "
                + previewPhase + ")" : "") + ", decidedTick=" + decidedTick + "]";
    }
}
