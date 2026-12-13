package localfieldtime.client.entity;

import localfieldtime.rate.StepClock;
import localfieldtime.time.RelativeClock;

/**
 * The client's clock for one governed root entity, relative to the client's rate: an entity at rate {@code r} takes
 * {@code r / clientRate} steps per client tick on average. Kept, phase included, while the entity stays governed.
 * Per client tick: {@link #advance}, then {@link #calls} vanilla ticks, {@link #classify}, and {@link #limitLead} if
 * {@link #needsClip}; each frame, {@link #partialTick} and the camera offsets. Pure; client main thread only.
 */
public final class EntityClock {
    /** How the entity is drawn at a slow rate ({@link DrawRule}). */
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

        public boolean selfMoving() {
            return selfMoving;
        }
    }

    /** Vanilla calls of one root in one client tick, at most. */
    public static final int MAX_CALLS = 32;

    private int phase;
    private int phaseBefore;
    private int steps;
    private int rate = StepClock.QUARTERS_PER_STEP;
    /** The client's rate the phase is measured against: one client tick is {@code base} quarters. */
    private int base = StepClock.QUARTERS_PER_STEP;
    /**
     * Whether a step was taken at a slow rate since creation or the last tick that was not slow. Only such a step may
     * be spread by lag drawing: after a tick that was not slow, the old-position fields span that tick's movement.
     */
    private boolean slowStepTaken;

    private Kind kind = Kind.LAG;
    private double vx;
    private double vy;
    private double vz;
    private double leadLimit = 1.0;

    /** The table's tick in which this clock was last governed. */
    long lastTick;

    /** {@link #advance(int, int)} with the client at normal speed: the server's rule. */
    public int advance(int rateQuarters) {
        return advance(rateQuarters, StepClock.QUARTERS_PER_STEP);
    }

    /**
     * Advances by one client tick and returns the steps earned ({@link RelativeClock}). A change of client rate
     * converts the phase, so a lead-drawn projectile keeps its fraction of a step; lag drawing holds until the next
     * slow step, because its partial anticipated a tick at the old rate.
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
     * How many times vanilla's per-entity tick runs for {@code steps} earned: all of them only for a self-moving root
     * without passengers; at most 1 otherwise, since a living entity's movement comes from the server, a vehicle's
     * interpolation would run ahead, and vanilla ticks passengers on every call.
     */
    public static int calls(int steps, Mover mover, boolean hasPassengers) {
        return Math.min(MAX_CALLS, mover.selfMoving() && !hasPassengers ? steps : Math.min(steps, 1));
    }

    /** Records how the entity is drawn, from its state after this client tick; resets the lead limit to one step. */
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

    /** Limits the lead to the first block hit h on the step from the entity's position f along its velocity. */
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

    /** The camera x that draws the entity shifted: the renderer subtracts the camera, so it moves the other way. */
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

    public int base() {
        return base;
    }

    public boolean slowStepTaken() {
        return slowStepTaken;
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public String toString() {
        return "EntityClock[phase=" + phase + ", steps=" + steps + ", rate=" + rate + ", kind=" + kind + "]";
    }
}
