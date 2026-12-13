package localtime.field;

/**
 * Outcome of a request to activate a field or change its rate. Distinguishes each rejection reason so it can be
 * reported to the requesting client.
 *
 * <p>{@link FieldRegistry} returns every value except {@link #REJECTED_NOT_AUTHORISED} and {@link #REJECTED_NOT_ALIVE};
 * those checks need the game and are made by {@code FieldManager} before the registry is consulted.
 */
public enum ActivationResult {
    /** The owner had no active field and now has one. */
    ACTIVATED(true),
    /** The owner already had an active field in this dimension; its rate was changed. */
    RATE_CHANGED(true),
    /** The owner already had an active field in this dimension at exactly this rate; nothing changed. */
    UNCHANGED(true),
    /** The requester may not activate fields (Local-Time.md, page 2, "Authority"). Nothing changed. */
    REJECTED_NOT_AUTHORISED(false),
    /** The rate is not in the server's current list of usable rates. Nothing changed. */
    REJECTED_RATE_NOT_USABLE(false),
    /** The dimension already has the maximum number of simultaneous fields. Nothing changed. */
    REJECTED_DIMENSION_FULL(false),
    /** The requester is dead or dying; such a field could not survive the next snapshot. Nothing changed. */
    REJECTED_NOT_ALIVE(false);

    private final boolean success;

    ActivationResult(boolean success) {
        this.success = success;
    }

    /** True when the owner's field is active at the requested rate after the call. */
    public boolean isSuccess() {
        return success;
    }
}
