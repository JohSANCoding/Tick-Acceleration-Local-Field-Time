package localtime.gametest;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import localtime.LocalTime;
import localtime.gametest.support.Cancellations;
import localtime.gametest.support.FirstError;
import localtime.gametest.support.Reflect;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Test-only observers of {@code Player.tick()} runs, through NeoForge's {@link PlayerTickEvent} (fired at the start and
 * end of {@code Player.tick}, so once per local simulation step of a server player). Listeners are registered on first
 * use and do nothing while nothing is watched.
 *
 * <ul>
 * <li>{@link #steps} counts every {@code Player.tick} run of a player since it was first watched.</li>
 * <li>A {@link Trace} runs an optional action at the start of each of the next {@code limit} steps of a player and
 * records a sample after each of them, so two players can be compared after equal local steps.</li>
 * </ul>
 */
final class PlayerProbe {
    private static boolean registered;
    private static final Map<ServerPlayer, int[]> COUNTS = new IdentityHashMap<>();
    private static final List<Trace> TRACES = new ArrayList<>();
    private static final FirstError ERROR = new FirstError();
    private static final Cancellations CANCELLATIONS = new Cancellations();

    private PlayerProbe() {
    }

    /** Sends the cancellation of every later watch and trace to {@code sink} (the running test's clean-up). */
    static void sendCancellationsTo(Consumer<Runnable> sink) {
        CANCELLATIONS.sendTo(sink);
    }

    static void stopSendingCancellationsTo(Consumer<Runnable> sink) {
        CANCELLATIONS.stopSendingTo(sink);
    }

    /** Action at the start of a traced step: the player and the 0-based step index within the trace. */
    interface BeforeStep {
        void run(ServerPlayer player, int step);
    }

    static final class Trace {
        final ServerPlayer player;
        final int limit;
        final Function<ServerPlayer, String> sampler;
        final BeforeStep before;
        final List<String> samples = new ArrayList<>();
        int steps;

        private Trace(ServerPlayer player, int limit, Function<ServerPlayer, String> sampler, BeforeStep before) {
            this.player = player;
            this.limit = limit;
            this.sampler = sampler;
            this.before = before;
        }

        boolean done() {
            return steps >= limit;
        }

        void stop() {
            TRACES.remove(this);
        }
    }

    /** Starts counting {@code Player.tick} runs of {@code player} (idempotent). */
    static Runnable watch(ServerPlayer player) {
        register();
        COUNTS.putIfAbsent(player, new int[1]);
        return CANCELLATIONS.register(() -> unwatch(player));
    }

    /** {@code Player.tick} runs of {@code player} since {@link #watch}. */
    static int steps(ServerPlayer player) {
        int[] c = COUNTS.get(player);
        return c == null ? 0 : c[0];
    }

    /** The mining clock ({@code ServerPlayerGameMode.gameTicks}): one per run of its {@code tick()}. */
    static int gameTicks(ServerPlayer p) {
        return Reflect.getInt(p.gameMode, ServerPlayerGameMode.class, "gameTicks");
    }

    static void unwatch(ServerPlayer player) {
        COUNTS.remove(player);
        TRACES.removeIf(t -> t.player == player);
    }

    /** Traces the next {@code limit} steps of {@code player}; {@code before} may be null. */
    static Trace trace(ServerPlayer player, int limit, Function<ServerPlayer, String> sampler, BeforeStep before) {
        register();
        Trace t = new Trace(player, limit, sampler, before);
        TRACES.add(t);
        CANCELLATIONS.register(t::stop);
        return t;
    }

    static Throwable takeError() {
        return ERROR.take();
    }

    /** The first error not yet taken, or {@code null}; leaves it in place. */
    static Throwable peekError() {
        return ERROR.peek();
    }

    private static void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(PlayerTickEvent.Pre.class, PlayerProbe::onPre);
        NeoForge.EVENT_BUS.addListener(PlayerTickEvent.Post.class, PlayerProbe::onPost);
    }

    private static void onPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        int[] c = COUNTS.get(p);
        if (c != null) {
            c[0]++;
        }
        if (TRACES.isEmpty()) {
            return;
        }
        for (Trace t : List.copyOf(TRACES)) {
            if (t.player == p && !t.done() && t.before != null) {
                try {
                    t.before.run(p, t.steps);
                } catch (RuntimeException | Error e) {
                    fail(t, e);
                }
            }
        }
    }

    private static void onPost(PlayerTickEvent.Post event) {
        if (TRACES.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        for (Trace t : List.copyOf(TRACES)) {
            if (t.player == p && !t.done()) {
                try {
                    t.samples.add(t.sampler.apply(p));
                } catch (RuntimeException | Error e) {
                    fail(t, e);
                }
                t.steps++;
            }
        }
    }

    private static void fail(Trace t, Throwable e) {
        LocalTime.LOGGER.error("LocalTime GameTest player probe failed", e);
        ERROR.record(e);
        t.stop();
    }
}
