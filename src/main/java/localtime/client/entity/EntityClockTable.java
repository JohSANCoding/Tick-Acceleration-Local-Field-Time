package localtime.client.entity;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The client's clocks of governed root entities, keyed by identity (unit W6a, rule C2). A clock lives while its entity
 * is governed: {@link #govern} on each client tick it is governed, {@link #release} when it is visited and not
 * governed. A clock not governed in the previous client tick (its entity was removed, unloaded or no longer ticked) is
 * dropped by the next {@link #beginTick}, so entities do not leak. {@link #clear} forgets everything (logout, level
 * change, no fields).
 *
 * <p>No Minecraft types, so this is testable on a plain JVM. Client main thread only.
 *
 * @param <K> the entity type
 */
public final class EntityClockTable<K> {
    private final Map<K, EntityClock> clocks = new IdentityHashMap<>();
    private long tick;

    /** Starts a client tick: drops every clock that was not governed in the previous one. */
    public void beginTick() {
        long previous = tick;
        clocks.values().removeIf(clock -> clock.lastTick != previous);
        tick++;
    }

    /** The clock of a governed entity, created at phase 0 if it has none, marked as governed this tick. */
    public EntityClock govern(K entity) {
        EntityClock clock = clocks.computeIfAbsent(entity, e -> new EntityClock());
        clock.lastTick = tick;
        return clock;
    }

    /** Drops the clock of an entity that is not governed. */
    public void release(K entity) {
        clocks.remove(entity);
    }

    /** The entity's clock, or {@code null}. */
    public EntityClock get(K entity) {
        return clocks.isEmpty() ? null : clocks.get(entity);
    }

    public boolean isEmpty() {
        return clocks.isEmpty();
    }

    public int size() {
        return clocks.size();
    }

    /** Forgets every clock. Does nothing when there is none (it is called on every client tick without a field). */
    public void clear() {
        if (!clocks.isEmpty()) {
            clocks.clear();
        }
    }
}
