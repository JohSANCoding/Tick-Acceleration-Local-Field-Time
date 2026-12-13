package localtime.step.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import localtime.step.FieldClocks;

/**
 * The arithmetic of unit W4c (rules S1 to S5 and S10; the model is in ARCHITECTURE.md, section 2): which scheduled-tick
 * entries are held, pulled, shifted and by how much, and in which rounds a block-entity ticker created during the tick
 * steps.
 *
 * <p>Every entry keeps an ordinary absolute trigger in vanilla's queues. For an entry at a position inside a field the
 * invariant is: <b>{@code trigger - k} is the entry's remaining delay counted in that field's local steps</b>, where
 * {@code k} is the level's game time during the tick's scheduled-tick phase. {@code n} is always the steps the field
 * governing the entry's position earns this tick ({@link FieldClocks#steps}), or {@link #NOT_COVERED} (1) outside every
 * field.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM.
 */
public final class ScheduledTickRule {
    /** Steps of a position that no field covers: one, as vanilla. */
    public static final int NOT_COVERED = 1;

    /** Vanilla's per-queue limit of one collection ({@code ServerLevel.tick}: 65536), used per queue per extra round. */
    public static final int ROUND_LIMIT = 65536;

    private ScheduledTickRule() {
    }

    /** S1: whether an entry at a position earning {@code n} steps is held this tick. */
    public static boolean held(int n) {
        return n == 0;
    }

    /** S1: the held trigger, {@code max(trigger, k) + 1}: nothing at a zero-step position fires, overdue or not. */
    public static long hold(long trigger, long k) {
        return Math.max(trigger, k) + 1;
    }

    /**
     * S3: whether extra round {@code round} (2 or more) pulls an entry with {@code trigger} at a position earning
     * {@code n} steps: {@code n >= round} and {@code trigger <= k + round - 1}.
     */
    public static boolean pulled(long trigger, long k, int round, int n) {
        return round >= 2 && n >= round && trigger <= k + round - 1;
    }

    /**
     * S4: what an entry scheduled during extra round {@code round} at a position earning {@code n} steps gets added to
     * its trigger: {@code min(round, n) - 1}, and 0 in round one or when {@code n <= 1}.
     */
    public static long scheduleShift(int round, int n) {
        if (round < 2 || n <= 1) {
            return 0;
        }
        return Math.min(round, n) - 1;
    }

    /** S5: what the end-of-tick rebase subtracts from an entry at a position earning {@code n} steps: {@code n - 1}. */
    public static long rebaseShift(int n) {
        return n >= 2 ? n - 1 : 0;
    }

    /**
     * S3 order and limit: sorts {@code candidates} (the entries one round pulls from one queue) into {@code order}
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
     * S10: the first round in which a block-entity ticker added (or rebound) during round {@code addRound} (1 for
     * vanilla's own phases) takes a step: that round if its block-entity group has not started yet, otherwise the next.
     * For round one the step of that round is vanilla's own call.
     */
    public static int lateFirstRound(int addRound, boolean blockEntityGroupStarted) {
        return blockEntityGroupStarted ? addRound + 1 : addRound;
    }

    /**
     * S10: whether the late block-entity group steps, in extra round {@code round} (2 or more), a ticker whose first
     * round is {@code first} at a position earning {@code n} steps.
     */
    public static boolean lateSteps(int round, int first, int n) {
        return round >= 2 && round >= first && round <= n;
    }
}
