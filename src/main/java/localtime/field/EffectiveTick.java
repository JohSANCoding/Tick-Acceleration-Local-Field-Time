package localtime.field;

/**
 * The arithmetic of the effective tick (see {@link FieldManager#effectiveTick} and {@code FieldReply}), kept pure so it
 * can be tested without a server.
 *
 * <p>{@code MinecraftServer.getTickCount()} is a signed int that keeps counting past {@link Integer#MAX_VALUE} into
 * negative values (after about 1,243 days at 20 ticks per second). LocalTime reads it as an <b>unsigned 32-bit</b>
 * number, so a tick is always in 0 to {@link #MAX} ({@code 2^32 - 1}), and "the next tick" is one more modulo
 * {@code 2^32}: after {@code 2^32 - 1} (counter {@code -1}) comes 0 (counter {@code 0}).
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
