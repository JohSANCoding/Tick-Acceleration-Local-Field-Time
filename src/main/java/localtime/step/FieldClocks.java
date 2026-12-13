package localtime.step;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import localtime.clock.StepClock;
import localtime.field.Field;

/**
 * The clock of each field of one level: a quarter-step phase per field owner (Local-Time.md, page 3), so that every
 * ticker that starts its own clock in a field starts in phase with the tickers already there (W4a, finding F1).
 *
 * <p>Once per level tick, {@link #tick} advances the phase of every field in that tick's index by the field's rate
 * (only while the level runs normally; a frozen tick advances nothing) and remembers the phase it had before that
 * advance ({@link #phaseBefore}). A ticker's clock created in that tick starts at {@link #phaseBefore} and is then
 * advanced by the same rate, so it ends the tick at the field's phase and earns, on this and every later tick on which
 * both are advanced at the same rate, exactly the steps every other ticker in step with the field earns. The phase is
 * kept across rate changes of the same owner's field (page 3: "Keep fractional progress across rate changes") and
 * dropped as soon as that owner has no field in the index. A new field starts at phase 0.
 *
 * <p>Cost per level tick: one hash lookup per field in the index (at most {@code maxFieldsPerDimension}), plus one
 * pass over the entries when an owner has left the index. Allocates one entry when an owner's field first appears.
 *
 * <p>No Minecraft or NeoForge types, so this is testable on a plain JVM. Not thread-safe.
 */
public final class FieldClocks {
    private static final class Entry {
        /** Phase after this tick's advance. */
        int phase;
        /** Phase before this tick's advance. */
        int before;
        /** The tick generation in which the owner was last in the index. */
        long seen;
        /** Unit W4c, S11: steps the field has taken since its clock was created, before and after this tick. */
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
     * Steps {@code field} earns this tick (unit W4b): {@code (phaseBefore(owner) + rateQuarters) div 4}, the number every
     * ticker in step with the field earns. Does not allocate.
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
     * Unit W4c, S11: steps {@code owner}'s field had taken before this tick, counted since its clock was created (a
     * monotonic local time that restarts at 0 when the owner's clock is dropped); 0 if the owner has no field clock.
     */
    public long elapsedBefore(UUID owner) {
        Entry e = byOwner.get(owner);
        return e == null ? 0 : e.elapsedBefore;
    }

    /** Whether {@code owner} has a field clock. */
    public boolean has(UUID owner) {
        return byOwner.containsKey(owner);
    }

    /** Number of field clocks. */
    public int size() {
        return byOwner.size();
    }

    @Override
    public String toString() {
        return "FieldClocks[" + byOwner.size() + "]";
    }
}
