package localtime.net;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Per-sender staleness check for request sequence numbers. Pure: no Minecraft types. Not thread-safe; the server uses
 * it from the server thread only.
 *
 * <p><b>Start.</b> A client numbers its requests 1, 2, 3, ... from the start of each connection (the first request
 * carries 1). The server keeps no state for a sender until it accepts that sender's first request, and accepts that
 * first request whatever its number; it forgets the sender when the sender disconnects. So a reconnecting client,
 * which starts again at 1, is never rejected as stale.
 *
 * <p><b>Comparison and wrap-around.</b> Sequence numbers are 32-bit and compared with serial-number arithmetic
 * (as in RFC 1982): {@code candidate} is newer than {@code last} when {@code candidate - last}, computed with
 * {@code int} overflow, is positive, that is when {@code candidate} is 1 to 2<sup>31</sup>-1 steps ahead of
 * {@code last} going round the 32-bit circle. The client's counter simply overflows from
 * {@link Integer#MAX_VALUE} to {@link Integer#MIN_VALUE} and continues; that step counts as newer. A number equal to
 * the last accepted one, behind it, or exactly 2<sup>31</sup> ahead of it is stale. A client would need more than two
 * billion requests in one connection before the window could be exceeded.
 *
 * <p><b>What counts as accepted.</b> A request is accepted, and its number recorded, as soon as it passes this check,
 * whether or not the action it asks for then succeeds: a later-arriving older request must not override the outcome
 * of a newer one even if that newer one was rejected for another reason.
 *
 * @param <K> sender key, for example the player's UUID
 */
public final class SequenceTracker<K> {
    private final Map<K, Integer> lastAccepted = new HashMap<>();

    /** True when {@code candidate} is newer than {@code last} under serial-number arithmetic (see class comment). */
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
