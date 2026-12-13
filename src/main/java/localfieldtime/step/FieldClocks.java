package localfieldtime.step;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import localfieldtime.field.Field;
import localfieldtime.rate.StepClock;

/**
 * The clock of each field in one level: a quarter-step phase per field owner, advanced once per level tick. A ticker
 * that starts its own clock in a field starts at {@link #phaseBefore}, so all tickers of a field step on the same
 * ticks. The phase survives rate changes of the owner's field and is dropped when the owner has no field in the index;
 * a frozen tick advances nothing. Pure and not thread-safe.
 */
public final class FieldClocks {
    private static final class Entry {
        /** Phase after this tick's advance. */
        int phase;
        /** Phase before this tick's advance. */
        int before;
        /** The tick generation in which the owner was last in the index. */
        long seen;
        /** Steps the field has taken since its clock was created, before and after this tick. */
        long elapsedBefore;
        long elapsed;
    }

    private final HashMap<UUID, Entry> byOwner = new HashMap<>();
    private long generation;

    /**
     * Starts a level tick with that tick's fields (owners are unique, as in {@code FieldIndex}).
     *
     * @param fields  the fields of this tick's index
     * @param running whether the level runs normally this tick ({@code TickRateManager.runsNormally()}); when false no
     *                phase advances
     */
    public void tick(List<Field> fields, boolean running) {
        long g = ++generation;
        for (int i = 0, n = fields.size(); i < n; i++) {
            Field f = fields.get(i);
            Entry e = byOwner.get(f.owner());
            if (e == null) {
                e = new Entry();
                byOwner.put(f.owner(), e);
            }
            e.seen = g;
            e.before = e.phase;
            e.elapsedBefore = e.elapsed;
            if (running) {
                e.elapsed += StepClock.steps(e.phase, f.rateQuarters());
                e.phase = StepClock.nextPhase(e.phase, f.rateQuarters());
            }
        }
        if (byOwner.size() > fields.size()) {
            byOwner.values().removeIf(e -> e.seen != g); // an owner no longer has a field in this level
        }
    }

    /** Phase (0 to 3) of {@code owner}'s field before this tick's advance; 0 if the owner has no field clock. */
    public int phaseBefore(UUID owner) {
        Entry e = byOwner.get(owner);
        return e == null ? 0 : e.before;
    }

    /**
     * Steps {@code field} earns this tick: {@code (phaseBefore(owner) + rateQuarters) div 4}, the number every ticker
     * in step with the field earns.
     */
    public int steps(Field field) {
        return StepClock.steps(phaseBefore(field.owner()), field.rateQuarters());
    }

    /** Phase (0 to 3) of {@code owner}'s field after this tick's advance; 0 if the owner has no field clock. */
    public int phase(UUID owner) {
        Entry e = byOwner.get(owner);
        return e == null ? 0 : e.phase;
    }

    /**
     * Steps {@code owner}'s field had taken before this tick since its clock was created: a monotonic local time that
     * restarts at 0 when the clock is dropped; 0 without a clock.
     */
    public long elapsedBefore(UUID owner) {
        Entry e = byOwner.get(owner);
        return e == null ? 0 : e.elapsedBefore;
    }

    public boolean has(UUID owner) {
        return byOwner.containsKey(owner);
    }

    public int size() {
        return byOwner.size();
    }

    @Override
    public String toString() {
        return "FieldClocks[" + byOwner.size() + "]";
    }
}
