package localtime.step.block;

import java.util.ArrayList;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.FieldClocks;
import localtime.step.LevelStepper;
import localtime.step.RoundScheduler;
import localtime.step.world.ScheduledTickRule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

/**
 * Unit W4c, rule S10: tickers created (added, rebound or woken) during one level's tick do not wait for the next tick
 * when their field earns two or more steps. They step in the {@code "lateBlockEntities"} group, right after the
 * block-entity group of every round from their first round up to the field's steps. Owned by the level's
 * {@link BlockEntityStepper}. Server thread only.
 */
final class LateTickers {
    /** Unit W4c, S10: the late-ticker group's one driver target per tick. */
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
    /** Unit W4c, S10: the group right after the block-entity group that steps tickers created during the tick. */
    private final RoundScheduler.Group<Object> lateGroup;
    /** S10: tickers added or rebound during this tick at a position whose field earns two or more steps. */
    private final ArrayList<Late> late = new ArrayList<>();
    /** S10: whether tickers added now can be late tickers (from {@link #begin} to {@link #endTick}, while running). */
    private boolean lateOpen;
    /** S10: steps taken by late tickers in extra rounds this tick; for tests and diagnostics. */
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
        // W4c, S10: a driver for tickers created during this tick, when some field earns two or more steps.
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

    /** Called by {@link LevelStepper#runExtraRounds()} after the last round: tickers added from now on wait (S10). */
    void endTick() {
        lateOpen = false;
        late.clear();
    }

    /**
     * S10: a ticker added or rebound during round {@code r} of this tick, at a position whose governing field earns
     * {@code N >= 2} steps, steps in the late group of every round from its first round
     * ({@link ScheduledTickRule#lateFirstRound}) to {@code N}; in round one its step is vanilla's own call (if vanilla
     * visits it: a ticker added during vanilla's block-entity phase waits in vanilla's pending list). Its clock starts
     * now at the field's phase before this tick's advance, so it ends the tick in phase with the field and is planned
     * as an ordinary ticker from the next tick on. This replaces "new tickers wait" for such positions.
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

    /** S10: the late group's step in extra round {@code round}. */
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

    /** S10: steps late tickers took in extra rounds in the current (or last) tick. */
    int lateSteps() {
        return lateSteps;
    }

    private record Late(TickerSlots.Slot slot, int first, int n) {
    }
}
