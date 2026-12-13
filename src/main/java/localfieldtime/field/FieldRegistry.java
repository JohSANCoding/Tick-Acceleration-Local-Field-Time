package localfieldtime.field;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * Which players have an active field: owner UUID to dimension and rate. One field per owner, at most a set number per
 * dimension; a rejected request changes nothing and deactivation always succeeds. Centre and radius are set when a
 * {@link FieldIndex} is built. The dimension type is a parameter so the class has no Minecraft types. Not thread-safe.
 *
 * @param <D> dimension key type; must have consistent {@code equals} and {@code hashCode}
 */
public final class FieldRegistry<D> {
    /** One owner's active field. Immutable; a rate change replaces it. */
    public record ActiveField<D>(UUID owner, D dimension, int rateQuarters) {
        public ActiveField {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(dimension, "dimension");
        }
    }

    private final Map<UUID, ActiveField<D>> byOwner = new HashMap<>();
    /** Per dimension, insertion-ordered. A dimension with no fields has no entry. */
    private final Map<D, Map<UUID, ActiveField<D>>> byDimension = new HashMap<>();
    /** Told about every change; see {@link #setChangeListener}. */
    private Consumer<? super D> changeListener = dimension -> { };

    /**
     * Replaces the listener told, after each change, once per dimension whose set of fields changed (a field moved
     * between dimensions reports the old one first). Calls that change nothing do not call it. The listener must not
     * modify the registry.
     */
    public void setChangeListener(Consumer<? super D> listener) {
        this.changeListener = Objects.requireNonNull(listener, "listener");
    }

    /**
     * Activates {@code owner}'s field in {@code dimension} at {@code rateQuarters}, or changes its rate. Checks the
     * rate, then the dimension limit; a rate change of an existing field does not count against the limit. A field in
     * another dimension is replaced as a new activation there.
     *
     * @param maxPerDimension values below 1 reject every new activation, but rate changes are still accepted
     */
    public ActivationResult activate(UUID owner, D dimension, int rateQuarters, int maxPerDimension,
                                     IntPredicate usableRate) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(usableRate, "usableRate");
        if (!usableRate.test(rateQuarters)) {
            return ActivationResult.REJECTED_RATE_NOT_USABLE;
        }
        ActiveField<D> existing = byOwner.get(owner);
        if (existing != null && existing.dimension().equals(dimension)) {
            if (existing.rateQuarters() == rateQuarters) {
                return ActivationResult.UNCHANGED;
            }
            put(new ActiveField<>(owner, dimension, rateQuarters));
            changeListener.accept(dimension);
            return ActivationResult.RATE_CHANGED;
        }
        if (countIn(dimension) >= maxPerDimension) {
            return ActivationResult.REJECTED_DIMENSION_FULL;
        }
        if (existing != null) {
            deactivate(owner);
        }
        put(new ActiveField<>(owner, dimension, rateQuarters));
        changeListener.accept(dimension);
        return ActivationResult.ACTIVATED;
    }

    /** Turns off {@code owner}'s field; does nothing for an owner without one. Returns true if a field was removed. */
    public boolean deactivate(UUID owner) {
        ActiveField<D> removed = byOwner.remove(owner);
        if (removed == null) {
            return false;
        }
        Map<UUID, ActiveField<D>> inDimension = byDimension.get(removed.dimension());
        if (inDimension != null) {
            inDimension.remove(owner);
            if (inDimension.isEmpty()) {
                byDimension.remove(removed.dimension());
            }
        }
        changeListener.accept(removed.dimension());
        return true;
    }

    /** Drops every field, for example on server stop. */
    public void clear() {
        List<D> affected = byDimension.isEmpty() ? List.of() : List.copyOf(byDimension.keySet());
        byOwner.clear();
        byDimension.clear();
        for (D dimension : affected) {
            changeListener.accept(dimension);
        }
    }

    /** The owner's active field, or {@code null} if none. */
    public ActiveField<D> get(UUID owner) {
        return byOwner.get(owner);
    }

    public boolean isActive(UUID owner) {
        return byOwner.containsKey(owner);
    }

    /** Number of active fields in the dimension. Does not allocate. */
    public int countIn(D dimension) {
        Map<UUID, ActiveField<D>> inDimension = byDimension.get(dimension);
        return inDimension == null ? 0 : inDimension.size();
    }

    /** True when the dimension has at least one active field. Does not allocate. */
    public boolean hasAnyIn(D dimension) {
        return byDimension.containsKey(dimension);
    }

    /** A copy of the dimension's active fields in activation order (a rate change keeps the position). */
    public List<ActiveField<D>> activeIn(D dimension) {
        Map<UUID, ActiveField<D>> inDimension = byDimension.get(dimension);
        return inDimension == null ? List.of() : List.copyOf(inDimension.values());
    }

    /** Total number of active fields across all dimensions. */
    public int size() {
        return byOwner.size();
    }

    public boolean isEmpty() {
        return byOwner.isEmpty();
    }

    private void put(ActiveField<D> field) {
        byOwner.put(field.owner(), field);
        byDimension.computeIfAbsent(field.dimension(), d -> new LinkedHashMap<>()).put(field.owner(), field);
    }
}
