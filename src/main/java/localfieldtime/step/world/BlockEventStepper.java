package localfieldtime.step.world;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import localfieldtime.step.RoundScheduler;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.BlockEventData;

/**
 * Block events (pistons, note blocks, chests, bells...) in extra rounds, in fields only. Round one is vanilla's own
 * drain; in round r the queued events at positions earning r or more steps in block-ticking chunks run one at a time,
 * as vanilla runs them (so its de-duplication applies), until none is left; all others stay queued for vanilla. Events
 * are not held on a slow field's idle ticks (see ARCHITECTURE.md, section 7). Server thread only.
 */
public final class BlockEventStepper {
    private static final Object DRIVER = new Object() {
        @Override
        public String toString() {
            return "blockEventsDriver";
        }
    };

    private final ServerLevel level;
    private final ScheduledTickLevel access;
    private final ScheduledTickStepper steps;
    private final RoundScheduler.Group<Object> group;
    /** Events run in extra rounds this tick (reset when the next tick begins); for tests and diagnostics. */
    private int ran;

    public BlockEventStepper(ServerLevel level, RoundScheduler scheduler, ScheduledTickStepper steps) {
        this.level = level;
        this.access = (ScheduledTickLevel) level;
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
    public void begin() {
        ran = 0;
        if (steps.driverAdded()) {
            group.add(DRIVER, steps.maxSteps());
        }
    }

    public int ran() {
        return ran;
    }

    private void drain(int round) {
        if (round < 2) {
            return;
        }
        ObjectLinkedOpenHashSet<BlockEventData> events = access.localfieldtime$blockEvents();
        if (events.isEmpty()) {
            return;
        }
        ProfilerFiller profiler = Profiler.get();
        profiler.push("localfieldtimeBlockEvents");
        boolean savedHandling = access.localfieldtime$handlingTick();
        access.localfieldtime$setHandlingTick(true);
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
                if (access.localfieldtime$doBlockEvent(next)) {
                    BlockPos pos = next.pos();
                    level.getServer().getPlayerList().broadcast(null, pos.getX(), pos.getY(), pos.getZ(), 64.0,
                            level.dimension(),
                            new ClientboundBlockEventPacket(pos, next.block(), next.paramA(), next.paramB()));
                }
            }
        } finally {
            access.localfieldtime$setHandlingTick(savedHandling);
            profiler.pop();
        }
    }

    private boolean eligible(BlockEventData event, int round) {
        return steps.stepsAt(event.pos()) >= round && level.shouldTickBlocksAt(event.pos());
    }
}
