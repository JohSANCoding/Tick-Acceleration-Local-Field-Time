package localfieldtime.step.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import localfieldtime.rate.StepClock;
import org.junit.jupiter.api.Test;

class ScheduledTickRuleTest {

    // ---------------------------------------------------------------------------------------------------------------
    // The single decisions

    @Test
    void holdKeepsRemainingDelayAndNeverLetsAnOverdueEntryFire() {
        assertEquals(106, ScheduledTickRule.hold(105, 100), "future entry: one more tick, same remaining delay");
        assertEquals(101, ScheduledTickRule.hold(100, 100), "due now: not this tick");
        assertEquals(101, ScheduledTickRule.hold(90, 100), "overdue: next tick at the earliest");
        assertTrue(ScheduledTickRule.held(0));
        assertFalse(ScheduledTickRule.held(1));
        assertFalse(ScheduledTickRule.held(4));
    }

    @Test
    void roundPullsOnlyDueEntriesAtPositionsEarningTheRound() {
        long k = 1000;
        assertFalse(ScheduledTickRule.pulled(k, k, 1, 4), "round one is vanilla's");
        assertTrue(ScheduledTickRule.pulled(k + 1, k, 2, 4));
        assertFalse(ScheduledTickRule.pulled(k + 2, k, 2, 4));
        assertTrue(ScheduledTickRule.pulled(k + 3, k, 4, 4));
        assertFalse(ScheduledTickRule.pulled(k + 1, k, 3, 2), "a 2x position is not pulled in round 3");
        assertFalse(ScheduledTickRule.pulled(k, k, 2, 1));
        assertFalse(ScheduledTickRule.pulled(k, k, 2, 0));
    }

    @Test
    void shiftsAndRebase() {
        assertEquals(0, ScheduledTickRule.scheduleShift(1, 4));
        assertEquals(1, ScheduledTickRule.scheduleShift(2, 4));
        assertEquals(3, ScheduledTickRule.scheduleShift(4, 4));
        assertEquals(1, ScheduledTickRule.scheduleShift(4, 2), "min(r, N) - 1");
        assertEquals(0, ScheduledTickRule.scheduleShift(3, 1));
        assertEquals(0, ScheduledTickRule.scheduleShift(3, 0));
        assertEquals(3, ScheduledTickRule.rebaseShift(4));
        assertEquals(1, ScheduledTickRule.rebaseShift(2));
        assertEquals(0, ScheduledTickRule.rebaseShift(1));
        assertEquals(0, ScheduledTickRule.rebaseShift(0));
    }

    @Test
    void lateTickerRounds() {
        // Added in round one before the block-entity phase: vanilla's call is round one, then rounds 2 to N.
        int first = ScheduledTickRule.lateFirstRound(1, false);
        assertEquals(1, first);
        assertFalse(ScheduledTickRule.lateSteps(1, first, 4), "round one is vanilla's own call");
        for (int r = 2; r <= 4; r++) {
            assertTrue(ScheduledTickRule.lateSteps(r, first, 4), "round " + r);
        }
        assertFalse(ScheduledTickRule.lateSteps(5, first, 4));
        // Added during round one's block-entity phase: vanilla does not call it (pending list); rounds 2 to N.
        assertEquals(2, ScheduledTickRule.lateFirstRound(1, true));
        // Added in round 3 before that round's block-entity group: rounds 3 and 4.
        first = ScheduledTickRule.lateFirstRound(3, false);
        assertFalse(ScheduledTickRule.lateSteps(2, first, 4));
        assertTrue(ScheduledTickRule.lateSteps(3, first, 4));
        assertTrue(ScheduledTickRule.lateSteps(4, first, 4));
        // Added during round 3's block-entity group: round 4 only.
        first = ScheduledTickRule.lateFirstRound(3, true);
        assertFalse(ScheduledTickRule.lateSteps(3, first, 4));
        assertTrue(ScheduledTickRule.lateSteps(4, first, 4));
        // Added during the last round's block-entity group: nothing this tick.
        first = ScheduledTickRule.lateFirstRound(4, true);
        assertFalse(ScheduledTickRule.lateSteps(4, first, 4));
    }

    @Test
    void perRoundLimitTakesVanillaOrderAndKeepsTheRest() {
        List<Model.Entry> c = new ArrayList<>();
        c.add(new Model.Entry(0, 10, 2, 5));
        c.add(new Model.Entry(1, 10, 0, 9));
        c.add(new Model.Entry(2, 10, 2, 1));
        c.add(new Model.Entry(3, 9, 1, 7));
        List<Model.Entry> left = ScheduledTickRule.orderAndLimit(c, Model.INTRA, 2);
        assertEquals(List.of(1, 3), c.stream().map(e -> e.pos).toList(), "priority first, then sub-tick order");
        assertEquals(List.of(2, 0), left.stream().map(e -> e.pos).toList());
        List<Model.Entry> none = ScheduledTickRule.orderAndLimit(new ArrayList<>(c), Model.INTRA, 10);
        assertTrue(none.isEmpty());
    }

    // ---------------------------------------------------------------------------------------------------------------
    // The invariant, on a model queue that applies the rules tick by tick

    @Test
    void fourTimesFromRoundOneFromExtraRoundsAndAcrossTicks() {
        for (int d = 1; d <= 9; d++) {
            Model m = new Model();
            int f = m.field(16);
            int a = m.position(f);
            m.tick(); // field clock running
            m.repeater(a, d, 1, 6); // scheduled between ticks, re-arms itself from whatever round it fires in
            m.ticks(30);
            m.assertAllOnTime();
            assertTrue(m.fired.size() >= 6, "d = " + d + ": fired " + m.fired.size());
        }
    }

    @Test
    void fourTimesScheduledInEachExtraRound() {
        for (int r = 1; r <= 4; r++) {
            for (int d = 1; d <= 9; d++) {
                Model m = new Model();
                int f = m.field(16);
                int a = m.position(f);
                m.tick();
                m.scheduleInRound(a, d, r);
                m.ticks(10);
                m.assertAllOnTime();
                assertEquals(1, m.fired.size(), "r " + r + ", d " + d);
            }
        }
    }

    @Test
    void betweenTicksScheduleCountsFromTheNextStep() {
        for (int rate : new int[] {1, 2, 6, 8, 16, 32}) {
            for (int d = 1; d <= 9; d++) {
                Model m = new Model();
                int f = m.field(rate);
                int a = m.position(f);
                m.ticks(3);
                m.scheduleNow(a, d);
                m.ticks(60);
                m.assertAllOnTime();
                assertEquals(1, m.fired.size(), "rate " + rate + ", d " + d);
            }
        }
    }

    @Test
    void quarterSpeedHoldsEvenAnOverdueEntry() {
        Model m = new Model();
        int f = m.field(1);
        int a = m.position(f);
        m.ticks(2);
        // An overdue entry (its chunk could not tick for a while): it must fire on the next stepping tick, round one,
        // and never on a zero-step tick.
        m.scheduleRaw(a, m.k - 5);
        for (int i = 0; i < 8; i++) {
            m.tick();
            if (!m.fired.isEmpty()) {
                break;
            }
        }
        assertEquals(1, m.fired.size());
        Model.Firing fi = m.fired.get(0);
        assertEquals(1, fi.n, "fired on a stepping tick");
        assertEquals(1, fi.round);
    }

    @Test
    void fractionalRatesSixQuartersAndTwoQuarters() {
        for (int rate : new int[] {6, 2}) {
            for (int d = 1; d <= 6; d++) {
                Model m = new Model();
                int f = m.field(rate);
                int a = m.position(f);
                m.ticks(1);
                m.repeater(a, d, 1, 5);
                m.ticks(80);
                m.assertAllOnTime();
                assertEquals(5, m.fired.size(), "rate " + rate + ", d " + d);
            }
        }
    }

    @Test
    void twoOverlappingFieldsWithDifferentRatesAndAnOutsidePosition() {
        for (int d = 1; d <= 7; d++) {
            Model m = new Model();
            int fast = m.field(16);
            int slow = m.field(8);
            int half = m.field(2);
            int a = m.position(fast);
            int b = m.position(slow);
            int c = m.position(half);
            int out = m.position(-1);
            m.tick();
            // Each fires and schedules the next one at another position, through every pair of clocks.
            m.chain(new int[] {a, b, c, out, a, c, b, out, b, a}, d);
            m.ticks(200);
            m.assertAllOnTime();
            assertEquals(10, m.fired.size(), "d " + d);
        }
    }

    @Test
    void perRoundLimitLeavesEntriesPendingNotLost() {
        Model m = new Model();
        m.limit = 2;
        int f = m.field(16);
        int[] p = new int[5];
        for (int i = 0; i < p.length; i++) {
            p[i] = m.position(f);
        }
        m.tick();
        for (int i = 0; i < p.length; i++) {
            m.scheduleInRound(p[i], 1, 1); // all due in round 2
        }
        m.ticks(3);
        assertEquals(5, m.fired.size(), "every entry fired");
        assertEquals(List.of(2, 2, 3, 3, 4), m.fired.stream().map(x -> x.round).toList());
        assertEquals(List.of(p[0], p[1], p[2], p[3], p[4]), m.fired.stream().map(x -> x.pos).toList(),
                "vanilla order (sub-tick order here)");
    }

    @Test
    void outsideEntriesAreVanillaWhileAFieldElsewhereRunsExtraRounds() {
        Model m = new Model();
        int f = m.field(32);
        int in = m.position(f);
        int out = m.position(-1);
        m.tick();
        m.repeater(in, 2, 1, 50); // keeps the extra rounds busy
        m.repeater(out, 3, 1, 6);
        m.ticks(40);
        m.assertAllOnTime();
        for (Model.Firing fi : m.fired) {
            if (fi.pos == out) {
                assertEquals(1, fi.round, "an outside entry fires only in round one");
            }
        }
    }

    @Test
    void notRunningShiftsNothing() {
        Model m = new Model();
        int f = m.field(16);
        int a = m.position(f);
        m.tick();
        m.scheduleNow(a, 8);
        long before = m.triggerOf(a);
        m.running = false;
        m.ticks(5);
        assertEquals(before, m.triggerOf(a), "frozen ticks: no hold, pull or rebase");
        assertTrue(m.fired.isEmpty());
    }

    // ---------------------------------------------------------------------------------------------------------------

    /**
     * One queue of a level, a set of fields with field clocks, and positions governed by a field or by none. Each
     * {@link #tick()} holds, runs vanilla's round one, pulls in rounds 2 and up and rebases, using the rule functions.
     * Every entry records the local time of its position when it was scheduled and its delay; {@link #assertAllOnTime}
     * checks that it fired at exactly that local time plus its delay.
     */
    static final class Model {
        static final Comparator<Entry> INTRA = Comparator.<Entry>comparingInt(e -> e.priority)
                .thenComparingLong(e -> e.sub);

        static final class Entry {
            final int pos;
            long trigger;
            final int priority;
            final long sub;
            long dueLocal = -1;
            Runnable onFire = () -> { };

            Entry(int pos, long trigger, int priority, long sub) {
                this.pos = pos;
                this.trigger = trigger;
                this.priority = priority;
                this.sub = sub;
            }
        }

        record Firing(int pos, long tick, int round, int n, long local, long dueLocal) {
        }

        final List<Integer> rates = new ArrayList<>();
        final List<Integer> phases = new ArrayList<>();
        final List<Long> cumulative = new ArrayList<>();
        final List<Integer> fieldOf = new ArrayList<>();
        final Map<Integer, Entry> queue = new HashMap<>();
        final List<Firing> fired = new ArrayList<>();
        int limit = ScheduledTickRule.ROUND_LIMIT;
        boolean running = true;
        long k;
        long sub;
        long ticks;
        int[] steps = new int[0];
        /** Round being run (0 between ticks). */
        int round;

        int field(int rateQuarters) {
            rates.add(rateQuarters);
            phases.add(0);
            cumulative.add(0L);
            return rates.size() - 1;
        }

        int position(int field) {
            fieldOf.add(field);
            return fieldOf.size() - 1;
        }

        int n(int pos) {
            int f = fieldOf.get(pos);
            return f < 0 ? ScheduledTickRule.NOT_COVERED : steps[f];
        }

        /** Local time of {@code pos} now: before its steps this tick plus the steps it has taken so far. */
        long localNow(int pos) {
            int f = fieldOf.get(pos);
            long cum = f < 0 ? ticks - (round > 0 ? 1 : 0) : cumulativeBefore(f);
            if (round == 0) {
                return f < 0 ? ticks : cumulative.get(f);
            }
            return cum + Math.min(round, n(pos));
        }

        private long cumulativeBefore(int f) {
            return round > 0 ? cumulative.get(f) - steps[f] : cumulative.get(f);
        }

        Entry schedule(int pos, int delay) {
            if (queue.containsKey(pos)) {
                return null; // vanilla de-duplication
            }
            long trigger = k + delay; // vanilla: the level's game time plus the delay
            if (round >= 2 && running) {
                trigger += ScheduledTickRule.scheduleShift(round, n(pos));
            }
            Entry e = new Entry(pos, trigger, 0, sub++);
            e.dueLocal = localNow(pos) + delay;
            queue.put(pos, e);
            return e;
        }

        void scheduleNow(int pos, int delay) {
            schedule(pos, delay);
        }

        void scheduleRaw(int pos, long trigger) {
            Entry e = new Entry(pos, trigger, 0, sub++);
            queue.put(pos, e);
        }

        long triggerOf(int pos) {
            return queue.get(pos).trigger;
        }

        /** Schedules {@code pos} with {@code delay} from inside round {@code r} of the next tick. */
        void scheduleInRound(int pos, int delay, int r) {
            pending.add(new int[] {pos, delay, r});
        }

        private final List<int[]> pending = new ArrayList<>();

        void repeater(int pos, int delay, int r, int times) {
            int[] left = {times};
            Runnable[] arm = new Runnable[1];
            arm[0] = () -> {
                if (--left[0] > 0) {
                    Entry e = schedule(pos, delay);
                    if (e != null) {
                        e.onFire = arm[0];
                    }
                }
            };
            if (r == 1 && round == 0) {
                Entry e = schedule(pos, delay);
                e.onFire = arm[0];
            } else {
                throw new IllegalArgumentException();
            }
        }

        void chain(int[] positions, int delay) {
            Runnable[] next = new Runnable[positions.length + 1];
            next[positions.length] = () -> { };
            for (int i = positions.length - 1; i >= 0; i--) {
                int p = positions[i];
                Runnable after = next[i + 1];
                next[i] = () -> {
                    Entry e = schedule(p, delay);
                    e.onFire = after;
                };
            }
            next[0].run();
        }

        void ticks(int n) {
            for (int i = 0; i < n; i++) {
                tick();
            }
        }

        void tick() {
            if (!running) {
                return; // frozen: vanilla advances no game time and runs no scheduled work; nothing moves
            }
            k++;
            ticks++;
            steps = new int[rates.size()];
            int maxN = 0;
            for (int f = 0; f < rates.size(); f++) {
                int phase = phases.get(f);
                steps[f] = StepClock.steps(phase, rates.get(f));
                phases.set(f, StepClock.nextPhase(phase, rates.get(f)));
                cumulative.set(f, cumulative.get(f) + steps[f]);
                maxN = Math.max(maxN, steps[f]);
            }
            boolean driver = maxN >= 2;
            // Hold the entries at zero-step positions, once, before collection.
            for (Entry e : queue.values()) {
                if (ScheduledTickRule.held(n(e.pos))) {
                    e.trigger = ScheduledTickRule.hold(e.trigger, k);
                }
            }
            // Vanilla's round one.
            round = 1;
            runPending(1);
            List<Entry> due = new ArrayList<>();
            for (Entry e : queue.values()) {
                if (e.trigger <= k) {
                    due.add(e);
                }
            }
            ScheduledTickRule.orderAndLimit(due, INTRA, limit);
            fire(due);
            // Rounds 2 and up pull the entries due at each position's local time.
            for (int r = 2; driver && r <= maxN; r++) {
                round = r;
                runPending(r);
                due = new ArrayList<>();
                for (Entry e : queue.values()) {
                    if (ScheduledTickRule.pulled(e.trigger, k, r, n(e.pos))) {
                        due.add(e);
                    }
                }
                ScheduledTickRule.orderAndLimit(due, INTRA, limit);
                fire(due);
            }
            // End-of-tick rebase: each entry shifts by its position's steps minus one.
            if (driver) {
                for (Entry e : queue.values()) {
                    e.trigger -= ScheduledTickRule.rebaseShift(n(e.pos));
                }
            }
            round = 0;
        }

        private void runPending(int r) {
            for (int[] p : new ArrayList<>(pending)) {
                if (p[2] == r) {
                    pending.remove(p);
                    schedule(p[0], p[1]);
                }
            }
        }

        private void fire(List<Entry> due) {
            for (Entry e : due) {
                queue.remove(e.pos);
            }
            for (Entry e : due) {
                fired.add(new Firing(e.pos, ticks, round, n(e.pos), localNow(e.pos), e.dueLocal));
                e.onFire.run();
            }
        }

        void assertAllOnTime() {
            for (Firing f : fired) {
                if (f.dueLocal >= 0) {
                    assertEquals(f.dueLocal, f.local, "entry at position " + f.pos + " fired at tick " + f.tick
                            + " round " + f.round);
                }
                assertTrue(f.round <= Math.max(1, f.n), "fired in a round its position does not earn: " + f);
                assertTrue(f.n != 0, "fired on a zero-step tick: " + f);
            }
        }
    }
}
