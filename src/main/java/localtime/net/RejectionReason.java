package localtime.net;

import localtime.field.ActivationResult;

/**
 * Why a field request was rejected, as reported to the requesting client in a {@link FieldReply}. {@link #NONE} means
 * the request was accepted (which includes an "on" request for a field already active at that rate, and an "off"
 * request when no field was on). A rejected request changed nothing.
 *
 * <p>The wire id of each constant is fixed and independent of declaration order.
 */
public enum RejectionReason {
    /** Accepted. */
    NONE(0),
    /** The requester may not activate fields (Local-Time.md, page 2, "Authority"). Never given for "off". */
    NOT_AUTHORISED(1),
    /** The requested rate is not in the server's current list of usable rates. Never given for "off". */
    RATE_NOT_USABLE(2),
    /** The requester's dimension already has the maximum number of simultaneous fields. Never given for "off". */
    DIMENSION_FULL(3),
    /** The request's sequence number was not newer than the last request accepted from this player. */
    STALE(4),
    /** The requester is dead or dying, so a field could not be kept. Never given for "off". */
    NOT_ALIVE(5);

    private static final RejectionReason[] BY_ID = {NONE, NOT_AUTHORISED, RATE_NOT_USABLE, DIMENSION_FULL, STALE,
            NOT_ALIVE};

    private final int id;

    RejectionReason(int id) {
        this.id = id;
    }

    /** The id written on the wire. */
    public int id() {
        return id;
    }

    /** True for every constant except {@link #NONE}. */
    public boolean isRejection() {
        return this != NONE;
    }

    /** The constant with wire id {@code id}, or {@code null} if there is none. */
    public static RejectionReason byId(int id) {
        return id >= 0 && id < BY_ID.length ? BY_ID[id] : null;
    }

    /**
     * The reason reported for an activation outcome: {@link #NONE} for {@link ActivationResult#ACTIVATED},
     * {@link ActivationResult#RATE_CHANGED} and {@link ActivationResult#UNCHANGED}, and the matching rejection
     * otherwise.
     */
    public static RejectionReason of(ActivationResult result) {
        return switch (result) {
            case ACTIVATED, RATE_CHANGED, UNCHANGED -> NONE;
            case REJECTED_NOT_AUTHORISED -> NOT_AUTHORISED;
            case REJECTED_RATE_NOT_USABLE -> RATE_NOT_USABLE;
            case REJECTED_DIMENSION_FULL -> DIMENSION_FULL;
            case REJECTED_NOT_ALIVE -> NOT_ALIVE;
        };
    }
}
