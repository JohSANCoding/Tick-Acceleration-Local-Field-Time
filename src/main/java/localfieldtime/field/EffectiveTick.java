package localfieldtime.field;

/**
 * The arithmetic of the effective tick ({@link FieldManager#effectiveTick}), pure so it is unit-tested. The server's
 * signed tick counter is read as an unsigned 32-bit number, so a tick is always 0 to {@link #MAX} and "the next tick"
 * wraps from {@code 2^32 - 1} to 0 even after the counter has run past {@link Integer#MAX_VALUE}.
 */
public final class EffectiveTick {
    /** Largest effective tick: {@code 2^32 - 1}, the counter {@code -1} read as unsigned. */
    public static final long MAX = 0xFFFF_FFFFL;

    private EffectiveTick() {
    }

    /**
     * The effective tick for a server tick counter of {@code tickCount}: the counter read as unsigned when
     * {@code nextTick} is false, and one more, modulo {@code 2^32}, when it is true. Always in 0 to {@link #MAX}.
     */
    public static long of(int tickCount, boolean nextTick) {
        long unsigned = Integer.toUnsignedLong(tickCount);
        return nextTick ? (unsigned + 1L) & MAX : unsigned;
    }

    /** True when {@code tick} is a possible effective tick: 0 to {@link #MAX}. */
    public static boolean isValid(long tick) {
        return tick >= 0L && tick <= MAX;
    }
}
