package localfieldtime.net;

/** A payload read from the wire is malformed or out of bounds. The connection that sent it is closed. */
public final class WireException extends RuntimeException {
    public WireException(String message) {
        super(message);
    }
}
