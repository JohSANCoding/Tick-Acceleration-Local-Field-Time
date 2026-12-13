package localfieldtime.net;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Per-sender staleness check for request sequence numbers, with no Minecraft types; not thread-safe. A client numbers
 * requests from 1 each connection; a sender's first request is accepted whatever its number. A request is recorded
 * once it passes this check, even if its action is then rejected, so an older request arriving later cannot override
 * a newer one.
 *
 * @param <K> sender key, for example the player's UUID
 */
public final class SequenceTracker<K> {
    private final Map<K, Integer> lastAccepted = new HashMap<>();

    /**
     * Serial-number comparison (as in RFC 1982): newer when {@code candidate - last}, with {@code int} overflow, is
     * positive, so the counter may wrap from {@link Integer#MAX_VALUE} to {@link Integer#MIN_VALUE}.
     */
    public static boolean isNewer(int candidate, int last) {
        return candidate - last > 0;
    }

    /**
     * Accepts {@code sequence} from {@code sender} if it is the sender's first or is newer than the last accepted one,
     * and records it. Returns false, recording nothing, when it is stale.
     */
    public boolean tryAccept(K sender, int sequence) {
        Objects.requireNonNull(sender, "sender");
        Integer last = lastAccepted.get(sender);
        if (last != null && !isNewer(sequence, last)) {
            return false;
        }
        lastAccepted.put(sender, sequence);
        return true;
    }

    /** The last sequence accepted from {@code sender}, or empty if none since it was last forgotten. */
    public OptionalInt lastAccepted(K sender) {
        Integer last = lastAccepted.get(sender);
        return last == null ? OptionalInt.empty() : OptionalInt.of(last);
    }

    /** Forgets {@code sender}, for example on disconnect. Its next request is accepted whatever its number. */
    public void forget(K sender) {
        lastAccepted.remove(sender);
    }

    /** Forgets every sender. */
    public void clear() {
        lastAccepted.clear();
    }

    /** Number of senders with a recorded sequence. */
    public int size() {
        return lastAccepted.size();
    }
}
