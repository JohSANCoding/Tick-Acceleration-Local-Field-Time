package localtime.net;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Server to client: the complete set of active fields in one dimension, the receiving player's current one. Pure
 * value with its wire encoding. Each message replaces whatever the client knew about that dimension.
 *
 * <p>No positions are sent. The client finds each field's centre from the owner entity it already tracks, at the feet
 * of that entity's root vehicle, exactly as the server does. The owner's entity id is included for that lookup and
 * the owner's UUID for the overlap tie-break and to recognise the local player's own field.
 *
 * <p><b>Wire format</b> (in order):
 * <ol>
 *   <li>{@code dimension}: string (VarInt byte length, UTF-8), at most {@value Protocol#MAX_DIMENSION_ID_LENGTH}
 *       characters, of the form {@code namespace:path} ({@link Protocol#isDimensionId});</li>
 *   <li>count: VarInt, at least 0 and at most the remaining bytes divided by {@value #MIN_ENTRY_BYTES} (the
 *       smallest encoded entry);</li>
 *   <li>per entry: owner UUID (two longs, 16 bytes), owner entity id (VarInt, any value), rate in quarter-steps
 *       (VarInt, {@link Protocol#isFieldRate}), radius in blocks (VarInt, 1 to {@value Protocol#MAX_RADIUS}).</li>
 * </ol>
 * Owner UUIDs and entity ids must each be distinct.
 *
 * @param dimension the dimension id, for example {@code minecraft:overworld}
 * @param fields    the active fields; immutable
 */
public record FieldStates(String dimension, List<Entry> fields) {
    /** Bytes of the smallest possible encoded entry: 16 (UUID) + 1 + 1 + 1 (three one-byte VarInts). */
    public static final int MIN_ENTRY_BYTES = 19;

    /**
     * One active field.
     *
     * @param owner        the owner's UUID
     * @param entityId     the owner's entity id
     * @param rateQuarters the field's rate in quarter-steps
     * @param radius       the field's radius in blocks
     */
    public record Entry(UUID owner, int entityId, int rateQuarters, int radius) {
        public Entry {
            Objects.requireNonNull(owner, "owner");
            if (!Protocol.isFieldRate(rateQuarters)) {
                throw new IllegalArgumentException("not a field rate: " + rateQuarters);
            }
            if (!Protocol.isRadius(radius)) {
                throw new IllegalArgumentException("radius out of range: " + radius);
            }
        }
    }

    public FieldStates {
        if (!Protocol.isDimensionId(dimension)) {
            throw new IllegalArgumentException("not a dimension id: " + dimension);
        }
        fields = List.copyOf(fields);
        Set<UUID> owners = new HashSet<>();
        Set<Integer> entityIds = new HashSet<>();
        for (Entry e : fields) {
            if (!owners.add(e.owner())) {
                throw new IllegalArgumentException("two fields with owner " + e.owner());
            }
            if (!entityIds.add(e.entityId())) {
                throw new IllegalArgumentException("two fields with owner entity id " + e.entityId());
            }
        }
    }

    /** The entry whose owner is {@code owner}, or {@code null}. */
    public Entry fieldOf(UUID owner) {
        for (Entry e : fields) {
            if (e.owner().equals(owner)) {
                return e;
            }
        }
        return null;
    }

    public void write(WireWriter out) {
        out.writeUtf(dimension);
        out.writeVarInt(fields.size());
        for (Entry e : fields) {
            Wire.writeUuid(out, e.owner());
            out.writeVarInt(e.entityId());
            out.writeVarInt(e.rateQuarters());
            out.writeVarInt(e.radius());
        }
    }

    /** Reads and validates a field set. @throws WireException if it is malformed or out of bounds */
    public static FieldStates read(WireReader in) {
        String dimension = in.readUtf(Protocol.MAX_DIMENSION_ID_LENGTH);
        int count = Wire.readCount(in, MIN_ENTRY_BYTES, Integer.MAX_VALUE, "field states");
        List<Entry> fields = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID owner = Wire.readUuid(in);
            int entityId = in.readVarInt();
            int rate = in.readVarInt();
            int radius = in.readVarInt();
            fields.add(Wire.build("field states entry", () -> new Entry(owner, entityId, rate, radius)));
        }
        return Wire.build("field states", () -> new FieldStates(dimension, fields));
    }
}
