package localfieldtime.step.block;

import java.util.ArrayList;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.step.FieldClocks;
import localfieldtime.step.LevelStepper;
import localfieldtime.step.RoundScheduler;
import localfieldtime.step.world.ScheduledTickRule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

/**
 * Tickers created (added, rebound or woken) during a tick whose field earns two or more steps: they step in the late
 * group, right after the block-entity group, in every remaining round up to the field's steps. Without this a piston's
 * moving block would finish local ticks after its redstone and a sticky piston would drop its block. Owned by
 * {@link BlockEntityStepper}; server thread only.
 */
final class LateTickers {
    /** The late group's one driver target per tick. */
    private static final Object LATE_DRIVER = new Object() {
        @Override
        public String toString() {
            return "lateBlockEntitiesDriver";
        }
    };

    private final ServerLevel level;
    private final RoundScheduler scheduler;
    private final TickerSlots slots;
    private final FieldClocks fieldClocks;
    private final RoundScheduler.Group<Object> lateGroup;
    /** Tickers added or rebound during this tick at a position whose field earns two or more steps. */
    private final ArrayList<Late> late = new ArrayList<>();
    /** Whether tickers added now can be late tickers (from {@link #begin} to {@link #endTick}, while running). */
    private boolean lateOpen;
    /** Steps taken by late tickers in extra rounds this tick; for tests and diagnostics. */
    private int lateSteps;

    LateTickers(ServerLevel level, RoundScheduler scheduler, TickerSlots slots, FieldClocks fieldClocks) {
        this.level = level;
        this.scheduler = scheduler;
        this.slots = slots;
        this.fieldClocks = fieldClocks;
        this.lateGroup = scheduler.addGroup("lateBlockEntities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Object target) {
                return true;
            }

            @Override
            public void step(Object target) {
                stepLate(scheduler.currentRound());
            }
        });
    }

    /**
     * Starts the tick after the field clocks have advanced: forgets the last tick's late tickers and, when some field
     * of {@code index} earns two or more steps ({@code running}: the level runs normally), adds this tick's driver.
     */
    void begin(FieldIndex index, boolean running) {
        late.clear();
        lateSteps = 0;
        int maxSteps = 0;
        if (running) {
            for (Field f : index.fields()) {
                maxSteps = Math.max(maxSteps, fieldClocks.steps(f));
            }
        }
        lateOpen = maxSteps >= 2;
        if (lateOpen) {
            lateGroup.add(LATE_DRIVER, maxSteps);
        }
    }

    /** Called by {@link LevelStepper#runExtraRounds()} after the last round: tickers added from now on wait. */
    void endTick() {
        lateOpen = false;
        late.clear();
    }

    /**
     * Plans a ticker added, rebound or woken now, if its field earns N >= 2 steps: it steps in the late group of every
     * round from its first ({@link ScheduledTickRule#lateFirstRound}) to N, and in round one through vanilla's own call
     * if vanilla visits it. Its clock starts at the field's phase, so it is in phase from the next tick on.
     */
    void candidate(TickingBlockEntity ticker, BlockEntity blockEntity, boolean wake, FieldIndex index) {
        if (!lateOpen || blockEntity == null || blockEntity.getLevel() != level) {
            return;
        }
        BlockPos pos = blockEntity.getBlockPos();
        Field field = index.resolve(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (field == null) {
            return;
        }
        int n = fieldClocks.steps(field);
        if (n < 2) {
            return;
        }
        int round = scheduler.isRunning() ? scheduler.currentRound() : 1;
        // A woken ticker is an existing member of vanilla's list that took no step while asleep: in an extra round it
        // also takes this round's step, in the late group after the block-entity group (a new ticker waits a round).
        int first = wake && round >= 2
                ? round
                : ScheduledTickRule.lateFirstRound(round, slots.groupRoundStarted() >= round);
        // The same block entity may already have stepped this tick under its previous plan (it went to sleep after a
        // step and was woken later in the tick): never again in a round it has taken.
        TickerSlots.Slot previous = slots.get(ticker);
        boolean steppedThisTick = previous != null && previous.blockEntity == blockEntity
                && previous.steppedTick == slots.tickSerial();
        if (steppedThisTick) {
            first = Math.max(first, previous.steppedRound + 1);
        }
        if (first > n) {
            return; // nothing left this tick; planned as usual from the next tick
        }
        TickerSlots.Slot slot = new TickerSlots.Slot(ticker, blockEntity, pos.asLong(),
                fieldClocks.phaseBefore(field.owner()));
        slot.clock.advance(field.rateQuarters(), level.getGameTime());
        slot.earned = n;
        slot.taken = 1;
        if (steppedThisTick) {
            slot.steppedTick = slots.tickSerial();
            slot.steppedRound = previous.steppedRound;
        }
        if (previous != null) {
            previous.retired = true; // one live plan per wrapper: the old one takes no further step
        }
        slots.put(ticker, slot);
        late.add(new Late(slot, first, n));
    }

    /** The late group's step in extra round {@code round}. */
    private void stepLate(int round) {
        slots.markGroupRound(round);
        for (int i = 0; i < late.size(); i++) { // tickers added now have a later first round and are skipped
            Late l = late.get(i);
            if (!ScheduledTickRule.lateSteps(round, l.first, l.n) || !slots.stillEligible(l.slot)) {
                continue;
            }
            l.slot.taken = round - 1;
            lateSteps++;
            slots.extraStep(l.slot);
        }
    }

    /** Steps late tickers took in extra rounds in the current (or last) tick. */
    int lateSteps() {
        return lateSteps;
    }

    private record Late(TickerSlots.Slot slot, int first, int n) {
    }
}
