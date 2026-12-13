package localtime.step;

/**
 * A player's recent step allowances on the server (unit W3b, rules V1 and V2), and the two checks' arithmetic.
 *
 * <p>A client inside a field ticks once per local step and sends one movement packet per client tick, so a server tick
 * can receive up to N packets for an allowance of N, more when the network bunches them. {@link #max} gives the largest
 * allowance of the current server tick and the two before it (at least 1): the client's clock is not in lockstep with
 * the server's, and the round trip after a rate change or a field boundary lags by a tick or two.
 *
 * <p>Ticks are {@code MinecraftServer.getTickCount()} values. A tick without a record counts as 1 (ordinary).
 *
 * <p>No Minecraft types, so this is testable on a plain JVM. Server thread only.
 */
public final class AllowanceWindow {
    /** Server ticks covered: this one and the two before it. */
    public static final int TICKS = 3;
    /** Vanilla's packet count above which the "moved too quickly" budget collapses to one packet. */
    public static final int VANILLA_PACKET_CAP = 5;

    private static final int NEVER = Integer.MIN_VALUE;

    private final int[] ticks = {NEVER, NEVER, NEVER};
    private final int[] steps = new int[TICKS];

    /** Records {@code allowance} steps for server tick {@code tick}, replacing an older record of the same slot. */
    public void record(int tick, int allowance) {
        int i = Math.floorMod(tick, TICKS);
        ticks[i] = tick;
        steps[i] = allowance;
    }

    /** The largest allowance recorded for {@code tick} and the {@code TICKS - 1} ticks before it; at least 1. */
    public int max(int tick) {
        int max = 1;
        for (int i = 0; i < TICKS; i++) {
            int age = tick - ticks[i];
            if (ticks[i] != NEVER && age >= 0 && age < TICKS) {
                max = Math.max(max, steps[i]);
            }
        }
        return max;
    }

    /**
     * Rule V1: the packet count above which {@code handleMovePlayer} collapses its count to 1, for the window's largest
     * allowance {@code allowance}: {@code vanillaCap * max(1, allowance)}.
     */
    public static int packetCap(int vanillaCap, int allowance) {
        long cap = (long) vanillaCap * Math.max(1, allowance);
        return (int) Math.min(Integer.MAX_VALUE, cap);
    }

    /**
     * Rule V2: the steps added to the elapsed count when a client reports a finished break, for this server tick's
     * allowance {@code allowance}: {@code allowance - 1}, never negative (0 at normal and slow rates). A client in a
     * fast field may be up to that many steps ahead of the server's last tick.
     */
    public static int miningSlack(int allowance) {
        return Math.max(0, allowance - 1);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("AllowanceWindow[");
        for (int i = 0; i < TICKS; i++) {
            if (ticks[i] != NEVER) {
                sb.append(ticks[i]).append('=').append(steps[i]).append(' ');
            }
        }
        return sb.append(']').toString();
    }
}
