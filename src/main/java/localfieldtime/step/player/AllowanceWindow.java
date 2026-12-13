package localfieldtime.step.player;

/**
 * A player's step allowances of the last three server ticks and the arithmetic of the relaxed movement and mining
 * checks. A client in a field sends one movement packet per local step, and its clock is not in lockstep with the
 * server's (a rate change reaches it a tick or two late), so the checks use the largest recent allowance. A tick
 * without a record counts as 1. Pure; server thread only.
 */
public final class AllowanceWindow {
    /** Server ticks covered: this one and the two before it. */
    public static final int TICKS = 3;
    /** Vanilla's packet count above which the "moved too quickly" budget collapses to one packet. */
    public static final int VANILLA_PACKET_CAP = 5;

    private static final int NEVER = Integer.MIN_VALUE;

    private final int[] ticks = {NEVER, NEVER, NEVER};
    private final int[] steps = new int[TICKS];
    /** The server tick of {@link #slackUsed}. */
    private int slackTick = NEVER;
    /** Mining slack steps already taken by STOP actions in {@link #slackTick}. */
    private int slackUsed;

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
     * The packet count above which {@code handleMovePlayer} collapses its count to 1, for the window's largest
     * allowance: {@code vanillaCap * max(1, allowance)}.
     */
    public static int packetCap(int vanillaCap, int allowance) {
        long cap = (long) vanillaCap * Math.max(1, allowance);
        return (int) Math.min(Integer.MAX_VALUE, cap);
    }

    /**
     * The most steps that may be added, in total, to the elapsed counts of a player's finished breaks in one server
     * tick: {@code allowance - 1}, never negative. A client in a fast field may be that many steps ahead of the server.
     */
    public static int miningSlack(int allowance) {
        return Math.max(0, allowance - 1);
    }

    /**
     * Takes from one budget of {@link #miningSlack} steps per player per server tick, shared by all its STOP actions:
     * a STOP takes only the steps it needs to reach vanilla's acceptance, or nothing if what is left cannot.
     *
     * @param tick            the server tick ({@code MinecraftServer.getTickCount()})
     * @param allowance       the player's step allowance this tick
     * @param progressPerStep vanilla's {@code getDestroyProgress} of the block for this player
     * @param elapsed         vanilla's {@code j = gameTicks - destroyProgressStart}
     * @return the steps to add to {@code j}
     */
    public int takeMiningSlack(int tick, int allowance, float progressPerStep, int elapsed) {
        MiningProgress vanilla = new MiningProgress();
        vanilla.startFrom(progressPerStep, elapsed + 1);
        return takeMiningSlack(tick, allowance, vanilla, progressPerStep);
    }

    /**
     * The same per-tick budget applied to an accumulated break: each slack step is one more sample of {@code sample},
     * the speed STOP has just read. {@code progress} is not changed.
     *
     * @return the slack steps taken (to be priced at {@code sample})
     */
    public int takeMiningSlack(int tick, int allowance, MiningProgress progress, float sample) {
        if (tick != slackTick) {
            slackTick = tick;
            slackUsed = 0;
        }
        int available = miningSlack(allowance) - slackUsed;
        int need = slackNeeded(progress, sample, available);
        slackUsed += need;
        return need;
    }

    /**
     * The fewest extra samples {@code k}, 0 to {@code available}, of {@code sample} that bring {@code progress} to
     * vanilla's acceptance ({@code >= 0.7F}); 0 if none does (or {@code available} is not positive).
     */
    public static int slackNeeded(MiningProgress progress, float sample, int available) {
        if (available <= 0 || progress.value() >= STOP_THRESHOLD) {
            return 0;
        }
        for (int k = 1; k <= available; k++) {
            if (progress.valueWith(sample, k) >= STOP_THRESHOLD) {
                return k;
            }
        }
        return 0;
    }

    /** The mining slack steps already taken in server tick {@code tick}. */
    public int miningSlackUsed(int tick) {
        return tick == slackTick ? slackUsed : 0;
    }

    /**
     * The fewest extra steps {@code k}, 0 to {@code available}, for which vanilla's STOP check
     * {@code progressPerStep * (float) (elapsed + k + 1) >= 0.7F} holds, computed exactly as vanilla does; 0 if none
     * does (or {@code available} is not positive).
     */
    public static int slackNeeded(float progressPerStep, int elapsed, int available) {
        if (available <= 0 || accepted(progressPerStep, elapsed, 0)) {
            return 0;
        }
        for (int k = 1; k <= available; k++) {
            if (accepted(progressPerStep, elapsed, k)) {
                return k;
            }
        }
        return 0;
    }

    /** Vanilla's STOP acceptance with {@code extra} steps added to the elapsed count. */
    public static boolean accepted(float progressPerStep, int elapsed, int extra) {
        return progressPerStep * (float) (elapsed + extra + 1) >= STOP_THRESHOLD;
    }

    /** Vanilla's acceptance threshold of a finished break in {@code handleBlockBreakAction}. */
    public static final float STOP_THRESHOLD = 0.7F;

    /**
     * The "moved too quickly" budget per packet in {@code handleMovePlayer} ({@code 100.0F}, or {@code 300.0F} while
     * gliding) times the window's largest allowance, at least 1, as for the packet cap.
     */
    public static float movementBudget(float vanillaBudget, int allowance) {
        return vanillaBudget * Math.max(1, allowance);
    }

    /**
     * The "moved too quickly" limit of {@code handleMoveVehicle} (a squared distance) times {@code a * a}, with
     * {@code a = max(1, allowance)}: vanilla has no packet count there, and the last of {@code a} packets can be
     * {@code a} steps away, the same growth the player check gets from budget times {@code a} times packets.
     */
    public static double vehicleBudget(double vanillaLimit, int allowance) {
        double a = Math.max(1, allowance);
        return vanillaLimit * a * a;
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
