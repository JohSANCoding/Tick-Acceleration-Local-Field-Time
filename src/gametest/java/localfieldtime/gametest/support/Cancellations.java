package localfieldtime.gametest.support;

import java.util.function.Consumer;

/**
 * Where a test probe sends the cancellation of each task it registers: to the running test's clean-up, set by the
 * test's rig. A probe knows only this sink, not the rig, so a task that outlives its test (a timeout before it
 * completed) is still removed, and does not keep a discarded player or entity for the rest of the run.
 */
public final class Cancellations {
    private Consumer<Runnable> sink;

    /** Sends every later registration's cancellation to {@code sink}. */
    public void sendTo(Consumer<Runnable> sink) {
        this.sink = sink;
    }

    /** Stops sending to {@code sink}, if it is still the current one. */
    public void stopSendingTo(Consumer<Runnable> sink) {
        if (this.sink == sink) {
            this.sink = null;
        }
    }

    /** Hands {@code cancel} to the current sink, if any, and returns it as the registration's handle. */
    public Runnable register(Runnable cancel) {
        Consumer<Runnable> s = sink;
        if (s != null) {
            s.accept(cancel);
        }
        return cancel;
    }
}
