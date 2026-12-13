package localtime.step.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The arithmetic that keeps {@code trigger - k} equal to a scheduled entry's remaining delay in local steps ({@code k}
 * is the game time of the tick): which entries are held, pulled and shifted, and by how much; also the rounds in which
 * a block-entity ticker created during the tick steps. {@code n} is the steps of the field governing the position this
 * tick, or {@link #NOT_COVERED} outside every field. Pure.
 */
public final class ScheduledTickRule {
    /** Steps of a position that no field covers: one, as vanilla. */
    public static final int NOT_COVERED = 1;

    /** Vanilla's per-queue limit of one collection ({@code ServerLevel.tick}: 65536), used per queue per extra round. */
    public static final int ROUND_LIMIT = 65536;

    private ScheduledTickRule() {
    }

    /** Whether an entry at a position earning {@code n} steps is held this tick. */
    public static boolean held(int n) {
        return n == 0;
    }

    /** The held trigger, {@code max(trigger, k) + 1}: nothing at a zero-step position fires, overdue or not. */
    public static long hold(long trigger, long k) {
        return Math.max(trigger, k) + 1;
    }

    /**
     * Whether extra round {@code round} (2 or more) pulls an entry with {@code trigger} at a position earning
     * {@code n} steps: {@code n >= round} and {@code trigger <= k + round - 1}.
     */
    public static boolean pulled(long trigger, long k, int round, int n) {
        return round >= 2 && n >= round && trigger <= k + round - 1;
    }

    /**
     * What an entry scheduled during extra round {@code round} at a position earning {@code n} steps gets added to its
     * trigger: {@code min(round, n) - 1}, and 0 in round one or when {@code n <= 1}.
     */
    public static long scheduleShift(int round, int n) {
        if (round < 2 || n <= 1) {
            return 0;
        }
        return Math.min(round, n) - 1;
    }

    /** What the end-of-tick rebase subtracts from an entry at a position earning {@code n} steps: {@code n - 1}. */
    public static long rebaseShift(int n) {
        return n >= 2 ? n - 1 : 0;
    }

    /**
     * Sorts {@code candidates} (the entries one round pulls from one queue) into {@code order}
     * (vanilla's intra-tick order: priority, then sub-tick order) and moves everything past the first {@code limit} into
     * {@code leftovers}, which the caller puts back into its containers unchanged.
     */
    public static <E> void orderAndLimit(List<E> candidates, Comparator<? super E> order, int limit, List<E> leftovers) {
        candidates.sort(order);
        if (candidates.size() > limit) {
            List<E> tail = candidates.subList(limit, candidates.size());
            leftovers.addAll(tail);
            tail.clear();
        }
    }

    /** As {@link #orderAndLimit(List, Comparator, int, List)}, returning the leftovers. */
    public static <E> List<E> orderAndLimit(List<E> candidates, Comparator<? super E> order, int limit) {
        List<E> leftovers = new ArrayList<>();
        orderAndLimit(candidates, order, limit, leftovers);
        return leftovers;
    }

    /**
     * The first round in which a block-entity ticker added (or rebound) during round {@code addRound} (1 for
     * vanilla's own phases) takes a step: that round if its block-entity group has not started yet, otherwise the next.
     * For round one the step of that round is vanilla's own call.
     */
    public static int lateFirstRound(int addRound, boolean blockEntityGroupStarted) {
        return blockEntityGroupStarted ? addRound + 1 : addRound;
    }

    /**
     * Whether the late block-entity group steps, in extra round {@code round} (2 or more), a ticker whose first
     * round is {@code first} at a position earning {@code n} steps.
     */
    public static boolean lateSteps(int round, int first, int n) {
        return round >= 2 && round >= first && round <= n;
    }
}
