package localfieldtime.gametest;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import localfieldtime.LocalFieldTime;
import localfieldtime.gametest.support.Cancellations;
import localfieldtime.gametest.support.FirstError;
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
 * Runs the connection path of mock players, which the server never ticks: their connection is not in the server's
 * connection list, so {@code ServerPlayer.doTick} never runs. Once per server tick, after the last level's tick (where
 * vanilla ticks connections), it calls {@code Connection.tick()}, counts health packets and answers keepalives so long
 * tests are not kicked. No client packet ever arrives. Tasks from {@link #afterEachServerTick} run right after.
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
            if (p.level().getServer().getPlayerList().getPlayer(p.getUUID()) != p) {
                DRIVEN.remove(d); // removed by the test's clean-up (or disconnected)
                continue;
            }
            try {
                if (d.beforeConnectionTick != null) {
                    d.beforeConnectionTick.run();
                }
                tick(d);
            } catch (RuntimeException | Error e) {
                LocalFieldTime.LOGGER.error("GameTest connection driver failed for {}", p.getName().getString(), e);
                ERROR.record(e);
                DRIVEN.remove(d);
            }
        }
        for (BooleanSupplier t : List.copyOf(AFTER)) {
            boolean done;
            try {
                done = t.getAsBoolean();
            } catch (RuntimeException | Error e) {
                LocalFieldTime.LOGGER.error("GameTest after-tick task failed", e);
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
