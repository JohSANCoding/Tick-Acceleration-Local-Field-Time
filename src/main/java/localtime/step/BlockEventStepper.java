package localtime.step;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.BlockEventData;

/**
 * Unit W4c, rule S6: block events (pistons, note blocks, chests, bells...) in extra rounds, in-field only. Its phase
 * group ({@code "blockEvents"}) runs after random ticks and before entities, as vanilla's {@code runBlockEvents} does.
 *
 * <p>When this tick's scheduled-tick drivers were added ({@link ScheduledTickStepper#driverAdded()}), one driver target
 * with the largest steps joins the group. In round {@code r} it runs, in queue order, the level's queued block events
 * whose position has {@code N(P) >= r} and lies in a block-ticking chunk, removing only those (one at a time, so
 * vanilla's de-duplication applies exactly as in {@code runBlockEvents}), and repeats until no such event is left
 * (events queued while it runs count). Each event runs as vanilla runs one: {@code doBlockEvent} (the block must still
 * be there), and on success the same {@link ClientboundBlockEventPacket} to players within 64 blocks. Events elsewhere,
 * and in-field events in a chunk that is not block-ticking (vanilla would requeue them), stay queued for vanilla's
 * next {@code runBlockEvents}. {@code handlingTick} is true for the duration, as in vanilla's phase.
 *
 * <p><b>Round one.</b> Vanilla's own {@code runBlockEvents} is round one. A <em>piston</em> event (its block is a
 * {@code PistonBaseBlock}, modded subclasses included) whose position is covered by a field earning zero steps this
 * tick ({@link ScheduledTickStepper#zeroStepsAt}) is put back by vanilla's own deferral branch, as for a chunk that is
 * not block-ticking ({@code ServerLevelScheduledTickMixin}): it stays queued in order, keeps vanilla's de-duplication,
 * and runs on the first later tick on which its position earns a step. Piston events queued by callbacks during the
 * drain pass the same test. Only pistons are held because a piston re-reads its neighbour signal when its event runs,
 * so a held event that absorbed a later duplicate still ends in the right state; other blocks' events carry state in
 * their parameters (chest, ender chest and shulker box lid viewer counts) that de-duplication against a held event
 * would lose, so they take vanilla's drain on every tick, zero-step or not. Positions outside every field, and
 * positions earning a step, are untouched.
 *
 * <p>Server thread only.
 */
final class BlockEventStepper {
    private static final Object DRIVER = new Object() {
        @Override
        public String toString() {
            return "blockEventsDriver";
        }
    };

    private final ServerLevel level;
    private final ScheduledTickLevel access;
    private final RoundScheduler scheduler;
    private final ScheduledTickStepper steps;
    private final RoundScheduler.Group<Object> group;
    /** Events run in extra rounds this tick (reset when the next tick begins); for tests and diagnostics. */
    private int ran;

    BlockEventStepper(ServerLevel level, RoundScheduler scheduler, ScheduledTickStepper steps) {
        this.level = level;
        this.access = (ScheduledTickLevel) level;
        this.scheduler = scheduler;
        this.steps = steps;
        this.group = scheduler.addGroup("blockEvents", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Object target) {
                return true;
            }

            @Override
            public void step(Object target) {
                drain(scheduler.currentRound());
            }
        });
    }

    /** Starts this level's tick. Called after {@link ScheduledTickStepper#begin}. */
    void begin() {
        ran = 0;
        if (steps.driverAdded()) {
            group.add(DRIVER, steps.maxSteps());
        }
    }

    int ran() {
        return ran;
    }

    private void drain(int round) {
        if (round < 2) {
            return;
        }
        ObjectLinkedOpenHashSet<BlockEventData> events = access.localtime$blockEvents();
        if (events.isEmpty()) {
            return;
        }
        ProfilerFiller profiler = level.getProfiler();
        profiler.push("localtimeBlockEvents");
        boolean savedHandling = access.localtime$handlingTick();
        access.localtime$setHandlingTick(true);
        try {
            for (;;) {
                BlockEventData next = null;
                for (BlockEventData e : events) {
                    if (eligible(e, round)) {
                        next = e;
                        break;
                    }
                }
                if (next == null) {
                    return;
                }
                events.remove(next);
                ran++;
                if (access.localtime$doBlockEvent(next)) {
                    BlockPos pos = next.pos();
                    level.getServer().getPlayerList().broadcast(null, pos.getX(), pos.getY(), pos.getZ(), 64.0,
                            level.dimension(),
                            new ClientboundBlockEventPacket(pos, next.block(), next.paramA(), next.paramB()));
                }
            }
        } finally {
            access.localtime$setHandlingTick(savedHandling);
            profiler.pop();
        }
    }

    private boolean eligible(BlockEventData event, int round) {
        return steps.stepsAt(event.pos()) >= round && level.shouldTickBlocksAt(event.pos());
    }
}
