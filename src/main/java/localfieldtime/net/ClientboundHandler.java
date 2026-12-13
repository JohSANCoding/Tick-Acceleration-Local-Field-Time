package localfieldtime.net;

import net.minecraft.network.Connection;

/**
 * Receives server-to-client messages on the client's main thread; installed by client-only code with
 * {@link Network#setClientHandler}, so common code never refers to a client class. A queued call can run after its
 * session ended, so the implementation must drop a message whose {@link Connection} is not the current one.
 */
public interface ClientboundHandler {
    void onSettings(ServerSettings settings, Connection connection);

    void onFieldStates(FieldStates states, Connection connection);

    void onReply(FieldReply reply, Connection connection);
}
