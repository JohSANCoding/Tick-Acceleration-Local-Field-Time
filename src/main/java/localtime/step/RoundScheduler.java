package localtime.step;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Runs the extra simulation steps of one level's outer tick in interleaved rounds (Local-Time.md, page 3, "Use one
 * clock per target"):
 *
 * <pre>
 * for round in 2 .. maximumSteps:
 *     for phaseGroup in mappedVanillaOrder:
 *         for target in stableOrder(phaseGroup):
 *             if steps[target] &gt;= round and stillEligible(target):
 *                 runOneSimulationStep(target)
 * </pre>
 *
 * <p><b>Round one is not run here.</b> Round one is vanilla's own call, at the target's vanilla position in its
 * vanilla loop. While that loop runs, the Minecraft-side bridge {@linkplain Group#add adds} each target that earned
 * two or more steps, in the order vanilla visited it. {@link #runExtraRounds()} then runs rounds 2 and up, after the
 * vanilla phases that step things.
 *
 * <p><b>Phase groups.</b> A group is one vanilla phase (for example "entities"). Groups run in the order they were
 * {@linkplain #addGroup added}, which must be the mapped vanilla order of the level tick. Within a round, a group's
 * targets run in the order they were added. Every target still due takes its step of round {@code k} before any target
 * takes its step of round {@code k + 1}, in every group. Unit W1b adds one group (entities); later units add further
 * groups in their vanilla positions without changing this loop.
 *
 * <p><b>Dropping.</b> {@link Stepper#stillEligible} is asked immediately before every extra step. The first time it
 * answers false, the target is dropped for the rest of the outer tick and is never asked again.
 *
 * <p><b>New targets wait.</b> While rounds run, {@link Group#add} refuses every target, so anything created by a step
 * takes no extra steps in this outer tick.
 *
 * <p><b>Re-entrancy.</b> {@link #runExtraRounds()} called from inside a step is refused (returns {@link #REFUSED}) and
 * runs nothing; so is {@link #clear()}.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM. Not thread-safe; single (server) thread only.
 * Running rounds does not allocate.
 */
public final class RoundScheduler {
    /** Returned by {@link #runExtraRounds()} when called while rounds are already running. */
    public static final int REFUSED = -1;

    /** Runs one simulation step of a target of one phase group. */
    public interface Stepper<T> {
        /**
         * Whether {@code target} may still take a step now. Asked immediately before each extra step; a false answer
         * drops the target for the rest of the outer tick.
         */
        boolean stillEligible(T target);

        /** Runs exactly one simulation step of {@code target}. */
        void step(T target);
    }

    private final List<Group<?>> groups = new ArrayList<>();
    private boolean running;

    /**
     * Adds a phase group after all existing ones. Call in mapped vanilla order, before the first tick.
     *
     * @throws IllegalStateException while rounds are running
     */
    public <T> Group<T> addGroup(String name, Stepper<T> stepper) {
        if (running) {
            throw new IllegalStateException("cannot add a phase group while rounds are running");
        }
        Group<T> g = new Group<>(Objects.requireNonNull(name, "name"), Objects.requireNonNull(stepper, "stepper"));
        groups.add(g);
        return g;
    }

    /** True while {@link #runExtraRounds()} is running steps. */
    public boolean isRunning() {
        return running;
    }

    /** Number of targets waiting for extra rounds, over all groups. */
    public int pending() {
        int n = 0;
        for (Group<?> g : groups) {
            n += g.size;
        }
        return n;
    }

    /**
     * Runs rounds 2, 3, ... until no target is due, then forgets every target (whether or not the rounds completed).
     *
     * @return the number of extra steps run, or {@link #REFUSED} if called while rounds are already running (nothing
     *         is run and nothing is forgotten in that case)
     */
    public int runExtraRounds() {
        if (running) {
            return REFUSED;
        }
        running = true;
        try {
            int total = 0;
            for (int round = 2; pending() > 0; round++) {
                for (Group<?> g : groups) {
                    if (g.size > 0) {
                        total += g.runRound(round);
                    }
                }
            }
            return total;
        } finally {
            for (Group<?> g : groups) {
                g.forget();
            }
            running = false;
        }
    }

    /**
     * Forgets every target of every group without running anything, for example at the start of an outer tick.
     *
     * @return false (and nothing is forgotten) if called while rounds are running
     */
    public boolean clear() {
        if (running) {
            return false;
        }
        for (Group<?> g : groups) {
            g.forget();
        }
        return true;
    }

    /** The targets of one vanilla phase, in the order vanilla visited them in round one. */
    public final class Group<T> {
        private final String name;
        private final Stepper<T> stepper;
        private Object[] targets = new Object[16];
        private int[] steps = new int[16];
        private int size;

        private Group(String name, Stepper<T> stepper) {
            this.name = name;
            this.stepper = stepper;
        }

        /**
         * Records that {@code target} earned {@code earnedSteps} steps this outer tick and has just taken its first
         * (round one, run by vanilla). Only targets with two or more steps are kept; they take steps 2 to
         * {@code earnedSteps} in {@link #runExtraRounds()}. The caller adds each target at most once per outer tick.
         *
         * @return true if the target was kept for extra rounds; false if it earned fewer than two steps or rounds are
         *         running (a target added during the rounds takes no extra steps this outer tick)
         * @throws IllegalArgumentException if {@code earnedSteps} is negative
         */
        public boolean add(T target, int earnedSteps) {
            Objects.requireNonNull(target, "target");
            if (earnedSteps < 0) {
                throw new IllegalArgumentException("steps must not be negative: " + earnedSteps);
            }
            if (running || earnedSteps < 2) {
                return false;
            }
            if (size == targets.length) {
                targets = Arrays.copyOf(targets, size * 2);
                steps = Arrays.copyOf(steps, size * 2);
            }
            targets[size] = target;
            steps[size] = earnedSteps;
            size++;
            return true;
        }

        /** Number of targets still due a step. */
        public int size() {
            return size;
        }

        public String name() {
            return name;
        }

        /**
         * Runs round {@code round} for every target still due (every kept target has at least {@code round} steps),
         * keeping the order, then drops targets that were ineligible or have taken all their steps.
         */
        @SuppressWarnings("unchecked")
        private int runRound(int round) {
            int ran = 0;
            int kept = 0;
            int n = size; // add() refuses while running, so size cannot grow during the round
            for (int i = 0; i < n; i++) {
                T target = (T) targets[i];
                int earned = steps[i];
                if (!stepper.stillEligible(target)) {
                    continue; // dropped for the rest of the outer tick
                }
                stepper.step(target);
                ran++;
                if (earned > round) {
                    targets[kept] = target;
                    steps[kept] = earned;
                    kept++;
                }
            }
            Arrays.fill(targets, kept, n, null);
            size = kept;
            return ran;
        }

        private void forget() {
            Arrays.fill(targets, 0, size, null);
            size = 0;
        }

        @Override
        public String toString() {
            return "Group[" + name + ", pending=" + size + "]";
        }
    }
}
