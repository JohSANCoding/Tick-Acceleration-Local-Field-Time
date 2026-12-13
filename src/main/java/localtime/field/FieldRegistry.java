package localtime.field;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * Which players have an active field: owner UUID to (dimension, rate in quarter-steps).
 *
 * <p>It stores neither centre nor radius: the centre follows the owner and the radius comes from config when a
 * {@link FieldIndex} snapshot is built.
 *
 * <p>Rules:
 * <ul>
 *   <li>One active field per owner. Activating again in the same dimension changes the rate and does not count
 *       twice against the limit.</li>
 *   <li>At most {@code maxPerDimension} simultaneous fields per dimension; an activation beyond it is rejected.</li>
 *   <li>An activation at a rate the caller's usable-rate check refuses is rejected. Checks run in the order rate,
 *       then limit. A rejected request changes nothing (an owner's existing field keeps its rate).</li>
 *   <li>Deactivation always succeeds and is idempotent (DECISIONS.md, D11).</li>
 * </ul>
 *
 * <p>The dimension type is a parameter so this class stays free of Minecraft types ({@code ResourceKey<Level>} in
 * the game, anything with value equality in tests). Not thread-safe; the game uses it from the server thread only.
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
     * Sets the listener told about every change of the registry's contents. It is called once per affected
     * dimension, after the change has been made, with the dimension whose set of fields changed:
     * <ul>
     *   <li>a new activation: the new dimension (and first, if the owner's field moved from another dimension, that
     *       other dimension);</li>
     *   <li>a rate change: the field's dimension;</li>
     *   <li>a deactivation that removed a field: the field's dimension;</li>
     *   <li>{@link #clear()}: every dimension that had a field.</li>
     * </ul>
     * Calls that change nothing ({@link ActivationResult#UNCHANGED}, rejections, deactivating an owner without a
     * field, clearing an empty registry) do not call it. The listener must not modify the registry.
     *
     * @param listener the listener; replaces the previous one
     */
    public void setChangeListener(Consumer<? super D> listener) {
        this.changeListener = Objects.requireNonNull(listener, "listener");
    }

    /**
     * Activates {@code owner}'s field in {@code dimension} at {@code rateQuarters}, or changes its rate.
     *
     * <p>If the owner has an active field in a different dimension, this is treated as a new activation in
     * {@code dimension} (checked against that dimension's limit); on success the old field is replaced.
     *
     * @param maxPerDimension the most simultaneous fields allowed in one dimension; values below 1 reject every new
     *                        activation (rate changes of an existing field are still accepted)
     * @param usableRate      the server's usable-rate check, for example membership in the usable preset list
     * @return {@link ActivationResult#ACTIVATED}, {@link ActivationResult#RATE_CHANGED},
     *         {@link ActivationResult#UNCHANGED}, {@link ActivationResult#REJECTED_RATE_NOT_USABLE} or
     *         {@link ActivationResult#REJECTED_DIMENSION_FULL}; never {@link ActivationResult#REJECTED_NOT_AUTHORISED}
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

    /**
     * Turns off {@code owner}'s field. Always succeeds; calling it for an owner without a field does nothing.
     *
     * @return true if a field was removed
     */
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
