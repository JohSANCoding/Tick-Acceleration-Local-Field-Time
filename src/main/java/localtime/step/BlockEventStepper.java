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
 * <p><b>Round one</b> is vanilla's own {@code runBlockEvents}, untouched: it runs every queued event in a block-ticking
 * chunk, inside a field or not. <b>Known limit:</b> block events queued at a position in a slow field on a tick where
 * the field earns no step are run by vanilla's drain in that tick, not at the field's next step. By phase: an event
 * queued before the drain of a stepping tick (by a scheduled tick, for example a repeater) runs on that tick and is on
 * time; an event queued after a tick's drain (by an entity stepping on a pressure plate, a block entity, or a player's
 * packet) runs at the next tick's drain, also when that tick earns no step. So a piston powered by direct player input,
 * or by a mob on a pressure plate on the field's stepping tick, can start up to {@code ceil(4 / rateQuarters) - 1}
 * ticks early (3 at 1/4x, 1 at 1/2x and 3/4x), and the moving block it creates takes one ordinary step on that tick.
 * Pistons driven from scheduled ticks inside the field (repeaters, torches, observers) are not affected. Holding such
 * events across ticks was tried and removed: a
 * held event can outlive the block it was queued for (a piston broken and replaced with another facing) and is not
 * saved; container events (chest, ender chest, shulker box) also carry viewer counts that de-duplication against a held
 * event would lose.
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
