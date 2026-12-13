package localtime.client.entity;

import localtime.clock.StepClock;

/**
 * The client's clock for one governed root entity (unit W6a, rules C2 to C4): its phase on the quarter-step clock, what
 * the last client tick earned, and what the renderer needs to draw it this tick. Created at phase 0 on the first client
 * tick the entity is governed; kept, phase included, while it stays governed, also across a change of field or rate;
 * dropped by {@link EntityClockTable} when it is not governed.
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

    private int phase;
    private int phaseBefore;
    private int steps;
    private int rate = StepClock.QUARTERS_PER_STEP;
    private boolean steppedYet;

    private Kind kind = Kind.LAG;
    private double vx;
    private double vy;
    private double vz;
    private double leadLimit = 1.0;

    /** The table's tick in which this clock was last governed. */
    long lastTick;

    /**
     * Advances the clock by one client tick at {@code rateQuarters} (the server's rule, {@link StepClock}) and returns
     * the steps earned.
     */
    public int advance(int rateQuarters) {
        phaseBefore = phase;
        steps = StepClock.steps(phase, rateQuarters);
        phase = StepClock.nextPhase(phase, rateQuarters);
        rate = rateQuarters;
        if (steps > 0) {
            steppedYet = true;
        }
        return steps;
    }

    /**
     * How many times vanilla's per-entity tick runs for {@code steps} earned (rule C3): {@code steps} for an entity
     * that is not living; at most 1 for a living entity, whose combined movement the server already sends.
     */
    public static int calls(int steps, boolean living) {
        return living ? Math.min(steps, 1) : steps;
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
        return kind == Kind.LEAD && steps == 0 && DrawRule.slow(rate);
    }

    /**
     * Limits the lead to the first block hit ({@code hx, hy, hz}) on the step from the entity's position
     * ({@code fx, fy, fz}) along its velocity.
     */
    public void limitLead(double fx, double fy, double fz, double hx, double hy, double hz) {
        leadLimit = DrawRule.fractionAlong(fx, fy, fz, vx, vy, vz, hx, hy, hz);
    }

    /** Whether drawing differs from vanilla this tick: only at a slow rate. */
    public boolean altersDrawing() {
        return DrawRule.slow(rate);
    }

    /** The partial tick to draw the entity (and, for a root, its passengers) with, given the frame's {@code pt}. */
    public float partialTick(float pt) {
        return kind == Kind.LAG
                ? DrawRule.lagPartial(phase, rate, steppedYet, pt)
                : DrawRule.leadPartial(phaseBefore, rate, steps, pt);
    }

    /** The shift of the drawn position along the velocity, as a fraction of one step. */
    public double shiftFraction(float pt) {
        return kind == Kind.LEAD ? DrawRule.leadShift(phaseBefore, rate, steps, leadLimit, pt) : 0.0;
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

    public boolean steppedYet() {
        return steppedYet;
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
