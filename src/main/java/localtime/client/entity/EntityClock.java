package localtime.client.entity;

import localtime.clock.RelativeClock;
import localtime.clock.StepClock;

/**
 * The client's clock for one governed root entity (unit W6a, rules C2 to C4): its phase on the quarter-step clock, what
 * the last client tick earned, and what the renderer needs to draw it this tick. Created at phase 0 on the first client
 * tick the entity is governed; kept, phase included, while it stays governed, also across a change of field or rate;
 * dropped by {@link EntityClockTable} when it is not governed. Since unit W3b the clock runs relative to the client's
 * own rate ({@code clientRate}, one client tick per local step of the local player): an entity at rate {@code r} takes
 * {@code r / clientRate} steps per client tick on average, and a change of the client's rate converts the phase.
 *
 * <p>Per client tick: {@link #advance} once, then the entity is ticked {@link #calls} times, then {@link #classify}
 * with its state after the tick, then, if {@link #needsClip}, {@link #limitLead} with the first block hit along its
 * next step. Each frame until the next client tick: {@link #partialTick} and {@link #cameraX} etc.
 *
 * <p>No Minecraft types, so this is testable on a plain JVM. Not thread-safe; client main thread only.
 */
public final class EntityClock {
    /** How the entity is drawn at a slow rate. */
    public enum Kind {
        /** Not a projectile: the last step is spread over the ticks to the next one. */
        LAG,
        /** A moving projectile: drawn ahead along its known next step. */
        LEAD,
        /** A projectile stuck in the ground or without velocity: held, then the step is interpolated. */
        STILL
    }

    /**
     * What kind of entity a governed root is, for {@link #calls}: the kinds the client moves by itself (it runs their
     * physics every client tick and the server only corrects them now and then) and the rest.
     */
    public enum Mover {
        PROJECTILE(true),
        ITEM(true),
        EXPERIENCE_ORB(true),
        FALLING_BLOCK(true),
        PRIMED_TNT(true),
        /** A living entity: its combined movement comes from the server. */
        LIVING(false),
        /** A boat or minecart: moved by packet interpolation, and it moves its passengers. */
        VEHICLE(false),
        OTHER(false);

        private final boolean selfMoving;

        Mover(boolean selfMoving) {
            this.selfMoving = selfMoving;
        }

        /** Whether the client moves this kind by itself. */
        public boolean selfMoving() {
            return selfMoving;
        }
    }

    /** Vanilla calls of one root in one client tick, at most (unit W3b, rule C2). */
    public static final int MAX_CALLS = 32;

    private int phase;
    private int phaseBefore;
    private int steps;
    private int rate = StepClock.QUARTERS_PER_STEP;
    /** The client's rate the phase is measured against (unit W3b): one client tick is {@code base} quarters. */
    private int base = StepClock.QUARTERS_PER_STEP;
    /**
     * Whether a step has been taken at a slow rate since the clock was created or last advanced at a rate that is not
     * slow. Only such a step may be spread by lag drawing: after a tick that is not slow the old-position fields hold
     * the start of that tick's whole movement (rule C3), which must not be drawn again.
     */
    private boolean slowStepTaken;

    private Kind kind = Kind.LAG;
    private double vx;
    private double vy;
    private double vz;
    private double leadLimit = 1.0;

    /** The table's tick in which this clock was last governed. */
    long lastTick;

    /** {@link #advance(int, int)} with the client at normal speed (4 quarters): the server's rule, {@link StepClock}. */
    public int advance(int rateQuarters) {
        return advance(rateQuarters, StepClock.QUARTERS_PER_STEP);
    }

    /**
     * Advances the clock by one client tick of a client at {@code clientRate} quarters, for an entity at
     * {@code rateQuarters}, and returns the steps earned ({@link RelativeClock}: {@code units = phase + rate},
     * {@code steps = units div clientRate}, {@code phase = units mod clientRate}). A change of {@code clientRate}
     * converts the phase to the new base, {@code floor(phase * clientRate / oldBase)} ({@link RelativeClock#convertPhase}),
     * so a lead-drawn projectile keeps the fraction of a step it was drawn ahead; lag drawing holds (partial 1) until the
     * next slow step, as after any tick that is not slow, because its partial anticipates one tick at the old base.
     */
    public int advance(int rateQuarters, int clientRate) {
        if (clientRate != base) {
            phase = RelativeClock.convertPhase(phase, base, clientRate);
            base = clientRate;
            slowStepTaken = false;
        }
        phaseBefore = phase;
        steps = RelativeClock.steps(phase, rateQuarters, clientRate);
        phase = RelativeClock.nextPhase(phase, rateQuarters, clientRate);
        rate = rateQuarters;
        if (!DrawRule.slow(rateQuarters, clientRate)) {
            slowStepTaken = false;
        } else if (steps > 0) {
            slowStepTaken = true;
        }
        return steps;
    }

    /**
     * How many times vanilla's per-entity tick runs for {@code steps} earned (rule C3): {@code steps} only for a root
     * the client moves by itself and that carries no passenger; at most 1 for every other root (a living entity, whose
     * combined movement the server already sends; a boat or minecart, whose packet interpolation and passengers a
     * repeated tick would run ahead; anything carrying a passenger, whose passengers vanilla ticks on every call).
     * Never more than {@link #MAX_CALLS}.
     */
    public static int calls(int steps, Mover mover, boolean hasPassengers) {
        return Math.min(MAX_CALLS, mover.selfMoving() && !hasPassengers ? steps : Math.min(steps, 1));
    }

    /**
     * Records how the entity is drawn, from its state after this client tick: whether it is a projectile, whether it
     * is stuck in the ground, and its velocity per step. Resets the lead limit to a whole step.
     */
    public void classify(boolean projectile, boolean stuck, double vx, double vy, double vz) {
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
        this.leadLimit = 1.0;
        if (!projectile) {
            kind = Kind.LAG;
        } else if (stuck || (vx == 0.0 && vy == 0.0 && vz == 0.0)) {
            kind = Kind.STILL;
        } else {
            kind = Kind.LEAD;
        }
    }

    /** Whether this tick's drawing leads along the velocity, so the next step must be checked for blocks. */
    public boolean needsClip() {
        return kind == Kind.LEAD && steps == 0 && DrawRule.slow(rate, base);
    }

    /**
     * Limits the lead to the first block hit ({@code hx, hy, hz}) on the step from the entity's position
     * ({@code fx, fy, fz}) along its velocity.
     */
    public void limitLead(double fx, double fy, double fz, double hx, double hy, double hz) {
        leadLimit = DrawRule.fractionAlong(fx, fy, fz, vx, vy, vz, hx, hy, hz);
    }

    /** Whether drawing differs from vanilla this tick: only at a rate below the client's. */
    public boolean altersDrawing() {
        return DrawRule.slow(rate, base);
    }

    /** The partial tick to draw the entity (and, for a root, its passengers) with, given the frame's {@code pt}. */
    public float partialTick(float pt) {
        return kind == Kind.LAG
                ? DrawRule.lagPartial(phase, rate, base, slowStepTaken, pt)
                : DrawRule.leadPartial(phaseBefore, rate, base, steps, pt);
    }

    /** The shift of the drawn position along the velocity, as a fraction of one step. */
    public double shiftFraction(float pt) {
        return kind == Kind.LEAD ? DrawRule.leadShift(phaseBefore, rate, base, steps, leadLimit, pt) : 0.0;
    }

    /**
     * The camera x to pass to the renderer so that the entity is drawn shifted: the renderer subtracts the camera
     * position from the entity position, so the camera moves the other way.
     */
    public double cameraX(double camX, float pt) {
        return camX - vx * shiftFraction(pt);
    }

    public double cameraY(double camY, float pt) {
        return camY - vy * shiftFraction(pt);
    }

    public double cameraZ(double camZ, float pt) {
        return camZ - vz * shiftFraction(pt);
    }

    public int phase() {
        return phase;
    }

    public int phaseBefore() {
        return phaseBefore;
    }

    public int steps() {
        return steps;
    }

    public int rate() {
        return rate;
    }

    /** The client's rate the phase is measured against. */
    public int base() {
        return base;
    }

    public boolean slowStepTaken() {
        return slowStepTaken;
    }

    public Kind kind() {
        return kind;
    }

    public double leadLimit() {
        return leadLimit;
    }

    @Override
    public String toString() {
        return "EntityClock[phase=" + phase + ", steps=" + steps + ", rate=" + rate + ", kind=" + kind + "]";
    }
}
