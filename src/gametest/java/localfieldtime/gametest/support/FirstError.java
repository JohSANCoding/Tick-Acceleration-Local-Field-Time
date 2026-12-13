package localfieldtime.gametest.support;

/**
 * The first error a test probe's task threw since it was last taken. Each probe keeps its own, so taking one probe's
 * error leaves the others'.
 */
public final class FirstError {
    private Throwable error;

    /** Keeps {@code e} unless an earlier error is still untaken. */
    public void record(Throwable e) {
        if (error == null) {
            error = e;
        }
    }

    /** The untaken first error, or {@code null}; leaves it in place. */
    public Throwable peek() {
        return error;
    }

    /** The first error since the last call, or {@code null}. */
    public Throwable take() {
        Throwable e = error;
        error = null;
        return e;
    }
}
