package localtime.gametest;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import localtime.LocalTime;
import localtime.gametest.support.Cancellations;
import localtime.gametest.support.FirstError;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Test-only: runs the connection path of GameTest mock players, which the server itself never runs.
 *
 * <p><b>Why.</b> {@code GameTestHelper.makeMockServerPlayerInLevel} (and the player factory in
 * {@link PlayerStepGameTests}, which copies it) gives the player a {@code Connection} on an {@code EmbeddedChannel}
 * and places it through {@code PlayerList.placeNewPlayer}. That connection is never added to
 * {@code ServerConnectionListener.connections} (only the Netty channel initialisers add to that list), so
 * {@code ServerConnectionListener.tick} never ticks it and {@code ServerPlayer.doTick} is never called for a mock
 * player. The level path ({@code ServerPlayer.tick} from the entity loop) does run for it.
 *
 * <p><b>What this does.</b> For each driven player, once per server tick, at the end of the tick of the last level in
 * {@code MinecraftServer.getAllLevels()} order ({@code LevelTickEvent.Post}, lowest priority): it calls
 * {@code Connection.tick()} on the player's connection, the call {@code ServerConnectionListener.tick} makes for a
 * real connection, which runs {@code ServerGamePacketListenerImpl.tick} (resetPosition, {@code doTick},
 * {@code absMoveTo(firstGood...)}, keepalive, ...). In vanilla the connection tick runs after every level has ticked
 * and before {@code PlayerList.tick}; the only code between the end of the last level tick and that point is other
 * {@code LevelTickEvent.Post} listeners, so the order relative to the level path is the real one. Differences from a
 * real connection: there is no client, so no packet ever arrives (no movement, no actions unless a test calls a handler
 * itself); the driver reads every packet the server queued on the embedded channel and counts health packets; it
 * answers each keepalive challenge immediately with the matching {@code ServerboundKeepAlivePacket}, as a
 * client would, so a test longer than 30 seconds is not kicked; and the real path for real clients is not exercised.
 *
 * <p>Tasks registered with {@link #afterEachServerTick} run right after the driven connection ticks, so they see the
 * state at the end of the server's player work for that tick.
 */
final class ConnectionDriver {
    private static boolean registered;
    private static final List<Driven> DRIVEN = new ArrayList<>();
    private static final List<BooleanSupplier> AFTER = new ArrayList<>();
    private static final FirstError ERROR = new FirstError();
    private static final Cancellations CANCELLATIONS = new Cancellations();

    private ConnectionDriver() {
    }

    /** Sends the cancellation of every later drive and after-tick task to {@code sink} (the test's clean-up). */
    static void sendCancellationsTo(Consumer<Runnable> sink) {
        CANCELLATIONS.sendTo(sink);
    }

    static void stopSendingCancellationsTo(Consumer<Runnable> sink) {
        CANCELLATIONS.stopSendingTo(sink);
    }

    /** One driven player and what its connection ticks produced. */
    static final class Driven {
        final ServerPlayer player;
        /** Runs right before each of this player's connection ticks, or null. */
        Runnable beforeConnectionTick;
        /** Health packets sent in each connection tick, in order. */
        final List<Integer> healthPackets = new ArrayList<>();

        private Driven(ServerPlayer player) {
            this.player = player;
        }
    }

    /** Starts driving {@code player}'s connection path from the next server tick on. */
    static Driven drive(ServerPlayer player) {
        register();
        Driven d = new Driven(player);
        DRIVEN.add(d);
        CANCELLATIONS.register(() -> DRIVEN.remove(d));
        return d;
    }

    /** Stops driving {@code player}. */
    static void stop(ServerPlayer player) {
        DRIVEN.removeIf(d -> d.player == player);
    }

    /** Runs {@code task} after the driven connection ticks of each server tick until it returns true. */
    static Runnable afterEachServerTick(BooleanSupplier task) {
        register();
        AFTER.add(task);
        return CANCELLATIONS.register(() -> AFTER.removeIf(t -> t == task));
    }

    /** The first error thrown by a task or a driven tick since the last call, or {@code null}. */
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
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LevelTickEvent.Post.class, ConnectionDriver::onLevelTickPost);
    }

    private static void onLevelTickPost(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || (DRIVEN.isEmpty() && AFTER.isEmpty())) {
            return;
        }
        ServerLevel last = null;
        for (ServerLevel l : level.getServer().getAllLevels()) {
            last = l;
        }
        if (level != last) {
            return;
        }
        for (Driven d : List.copyOf(DRIVEN)) {
            ServerPlayer p = d.player;
            if (p.server.getPlayerList().getPlayer(p.getUUID()) != p) {
                DRIVEN.remove(d); // removed by the test's clean-up (or disconnected)
                continue;
            }
            try {
                if (d.beforeConnectionTick != null) {
                    d.beforeConnectionTick.run();
                }
                tick(d);
            } catch (RuntimeException | Error e) {
                LocalTime.LOGGER.error("LocalTime GameTest connection driver failed for {}", p.getName().getString(), e);
                ERROR.record(e);
                DRIVEN.remove(d);
            }
        }
        for (BooleanSupplier t : List.copyOf(AFTER)) {
            boolean done;
            try {
                done = t.getAsBoolean();
            } catch (RuntimeException | Error e) {
                LocalTime.LOGGER.error("LocalTime GameTest after-tick task failed", e);
                ERROR.record(e);
                done = true;
            }
            if (done) {
                AFTER.remove(t);
            }
        }
    }

    private static void tick(Driven d) {
        Connection connection = d.player.connection.getConnection();
        connection.tick(); // what ServerConnectionListener.tick does for a real, connected connection
        int health = 0;
        if (connection.channel() instanceof EmbeddedChannel channel) {
            Object message;
            while ((message = channel.readOutbound()) != null) {
                if (message instanceof ClientboundSetHealthPacket) {
                    health++;
                } else if (message instanceof ClientboundKeepAlivePacket keepAlive) {
                    d.player.connection.handleKeepAlive(new ServerboundKeepAlivePacket(keepAlive.getId()));
                } else if (!(message instanceof Packet<?>)) {
                    ReferenceCountUtil.release(message);
                }
            }
        }
        d.healthPackets.add(health);
    }
}
