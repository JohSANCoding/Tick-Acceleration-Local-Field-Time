package localtime.net;

import net.minecraft.network.Connection;

/**
 * Receives the server-to-client messages on the client's main thread. The client installs its implementation with
 * {@link Network#setClientHandler} from client-only code, so that common code never refers to a client class.
 *
 * <p>Each call carries the {@link Connection} the payload arrived on. NeoForge queues handlers to the main thread, so
 * a call can run after that connection's session has ended; the implementation must then drop the message (compare
 * with the client's current connection) so it cannot write into the next session's state.
 */
public interface ClientboundHandler {
    void onSettings(ServerSettings settings, Connection connection);

    void onFieldStates(FieldStates states, Connection connection);

    void onReply(FieldReply reply, Connection connection);
}
