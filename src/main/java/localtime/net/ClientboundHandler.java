package localtime.net;

/**
 * Receives the server-to-client messages on the client's main thread. The client installs its implementation with
 * {@link Network#setClientHandler} from client-only code, so that common code never refers to a client class.
 */
public interface ClientboundHandler {
    void onSettings(ServerSettings settings);

    void onFieldStates(FieldStates states);

    void onReply(FieldReply reply);
}
