package localfieldtime.step.block;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.step.FieldClocks;
import localfieldtime.step.RoundScheduler;
import localfieldtime.time.BlockOwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The planned tickers of one level's {@link BlockEntityStepper}: one {@link Slot} (live wrapper, block entity, position
 * and {@link TickerClock}) per ticker inside a field, the sweep of slots that are gone at the start of each tick, the
 * planned round-one call, and the scheduler's block-entity group with its recheck and extra step. Server thread only.
 */
final class TickerSlots {
    private final ServerLevel level;
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<Slot> group;
    /** The phase of each field of this level, by owner (the owning stepper's). */
    private final FieldClocks fieldClocks;
    /** Clock of each ticker inside a field, by live wrapper. Never saved. */
    private final Reference2ObjectOpenHashMap<TickingBlockEntity, Slot> slots = new Reference2ObjectOpenHashMap<>();
    /** The highest round whose block-entity group has started this tick (1: vanilla's own phase); 0 if none. */
    private int groupRoundStarted;
    /**
     * Counts this stepper's ticks ({@link BlockEntityStepper#begin}): tells a slot's step record of this tick from an
     * older one.
     */
    private int tickSerial;

    TickerSlots(ServerLevel level, RoundScheduler scheduler, FieldClocks fieldClocks) {
        this.level = level;
        this.scheduler = scheduler;
        this.fieldClocks = fieldClocks;
        this.group = scheduler.addGroup("blockEntities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Slot slot) {
                return TickerSlots.this.stillEligible(slot);
            }

            @Override
            public void step(Slot slot) {
                TickerSlots.this.extraStep(slot);
            }
        });
    }

    /** A new tick begins: slot step records of earlier ticks become old. */
    void nextTick() {
        tickSerial++;
    }

    /** The current tick's serial ({@link Slot#steppedTick}). */
    int tickSerial() {
        return tickSerial;
    }

    /** No block-entity group has started yet this tick. */
    void resetGroupRound() {
        groupRoundStarted = 0;
    }

    /** The highest round whose block-entity group has started this tick; 0 if none. */
    int groupRoundStarted() {
        return groupRoundStarted;
    }

    /** Called at the head of {@code Level.tickBlockEntities}: round one's block-entity group starts. */
    void beginRoundOne() {
        if (!scheduler.isRunning()) {
            groupRoundStarted = Math.max(groupRoundStarted, 1);
        }
    }

    void markGroupRound(int round) {
        if (round > groupRoundStarted) {
            groupRoundStarted = round;
        }
    }

    /**
     * Releases the clocks of tickers that are gone: removed, replaced, unloaded or rebound to another block entity, or
     * no longer covered by a field of {@code index}.
     */
    void sweep(FieldIndex index) {
        ObjectIterator<Reference2ObjectMap.Entry<TickingBlockEntity, Slot>> it = slots.reference2ObjectEntrySet()
                .fastIterator();
        while (it.hasNext()) {
            Slot slot = it.next().getValue();
            if (slot.ticker.isRemoved() || TickerViews.blockEntityOf(slot.ticker) != slot.blockEntity
                    // No field covers it any more: a final exit even if vanilla does not visit it (chunk not ticking).
                    || index.resolveBlock(BlockPos.getX(slot.pos), BlockPos.getY(slot.pos), BlockPos.getZ(slot.pos))
                            == null) {
                it.remove();
            }
        }
    }

    /** Final exit of {@code ticker} from every field: discards its clock; never feed normal speed into it. */
    void discard(TickingBlockEntity ticker) {
        if (!slots.isEmpty()) {
            slots.remove(ticker);
        }
    }

    Slot get(TickingBlockEntity ticker) {
        return slots.get(ticker);
    }

    /** Makes {@code slot} the plan of {@code ticker}. */
    void put(TickingBlockEntity ticker, Slot slot) {
        slots.put(ticker, slot);
    }

    /** Number of tickers with a clock. */
    int size() {
        return slots.size();
    }

    /**
     * Round one of {@code ticker}, bound to {@code blockEntity} at {@code pos} inside {@code field}, whose chunk would
     * tick it now: advances (or starts) its clock and returns whether vanilla makes the call; a ticker earning two or
     * more steps joins the block-entity group.
     */
    boolean roundOne(TickingBlockEntity ticker, BlockEntity blockEntity, BlockPos pos, Field field) {
        long packed = pos.asLong();
        Slot slot = slots.get(ticker);
        if (slot == null || slot.blockEntity != blockEntity || slot.pos != packed) {
            // A new clock starts in phase with its governing field, as the field was before this tick's advance, so
            // all tickers of a field step on the same ticks (hoppers in a loop keep vanilla's cooldown order).
            slot = new Slot(ticker, blockEntity, packed, fieldClocks.phaseBefore(field.owner()));
            Slot previous = slots.put(ticker, slot);
            if (previous != null) {
                previous.retired = true;
            }
        }
        int steps = slot.clock.advance(field.rateQuarters(), level.getGameTime());
        if (steps == 0) {
            BlockOwnTime.withheld(blockEntity, level); // own time stands still on a tick without a call
            return false; // slow field, no step earned this tick: not ticked at all
        }
        slot.earned = steps;
        slot.taken = 1;
        slot.steppedTick = tickSerial;
        slot.steppedRound = 1;
        BlockOwnTime.vanillaCall(blockEntity, level.getGameTime());
        BlockStepContext.setContext(blockEntity, slot.clock.base(), 1, steps);
        BlockEntityStepper.notifyObserver(blockEntity);
        if (steps >= 2) {
            group.add(slot, steps);
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Extra rounds

    /** The recheck before every extra step. Never loads a chunk. */
    boolean stillEligible(Slot slot) {
        if (scheduler.isRunning()) {
            markGroupRound(scheduler.currentRound()); // this round's block-entity group has started
        }
        if (slot.retired) {
            return false; // replaced by a newer plan for the same wrapper (LateTickers.candidate)
        }
        TickingBlockEntity ticker = slot.ticker;
        BlockEntity blockEntity = slot.blockEntity;
        if (!level.tickRateManager().runsNormally()
                || ticker.isRemoved()
                || TickerViews.blockEntityOf(ticker) != blockEntity
                || blockEntity.isRemoved()
                || blockEntity.getLevel() != level
                // The same check vanilla's loop uses before every call; it reads chunk tickets and loads nothing.
                || !level.shouldTickBlocksAt(blockEntity.getBlockPos())) {
            return false;
        }
        // Still the live wrapper registered for this position in its chunk (getChunkNow never loads a chunk), and the
        // chunk would really tick it now (vanilla's LevelChunk.isTicking, the check inside the bound ticker).
        BlockPos pos = blockEntity.getBlockPos();
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(BlockPos.getX(slot.pos)),
                SectionPos.blockToSectionCoord(BlockPos.getZ(slot.pos)));
        return chunk instanceof TickerViews.ChunkTickers tickers
                && tickers.localfieldtime$tickersInLevel().get(pos) == ticker
                && tickers.localfieldtime$isTicking(pos);
    }

    /** One extra step: the live wrapper's own {@code tick()}, exactly as vanilla's loop calls it. */
    void extraStep(Slot slot) {
        slot.taken++;
        slot.steppedTick = tickSerial;
        slot.steppedRound = scheduler.currentRound();
        BlockEntity savedBlockEntity = BlockStepContext.contextBlockEntity;
        long savedTime = BlockStepContext.contextTime;
        int savedRound = BlockStepContext.contextRound;
        int savedEarned = BlockStepContext.contextEarned;
        BlockOwnTime.extraCall(slot.blockEntity, level); // one more call this tick, one more tick of own time
        BlockStepContext.setContext(slot.blockEntity, slot.clock.base() + slot.taken - 1, slot.taken, slot.earned);
        try {
            BlockEntityStepper.notifyObserver(slot.blockEntity);
            slot.ticker.tick();
        } finally {
            BlockStepContext.setContext(savedBlockEntity, savedTime, savedRound, savedEarned);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests and diagnostics

    /** The slot of the ticker at {@code pos}, or {@code null}. */
    Slot slotAt(BlockPos pos) {
        long packed = pos.asLong();
        for (Slot slot : slots.values()) {
            if (slot.pos == packed) {
                return slot;
            }
        }
        return null;
    }

    /** One ticker inside a field: its live wrapper, the block entity and position it was planned for, its clock. */
    static final class Slot {
        final TickingBlockEntity ticker;
        final BlockEntity blockEntity;
        final long pos;
        final TickerClock clock;
        /** Steps earned this tick and steps taken so far (the round of the last step). */
        int earned;
        int taken;
        /** The tick ({@link #tickSerial}) and round of the last step this block entity took under any of its plans. */
        int steppedTick;
        int steppedRound;
        /**
         * Replaced in {@link #slots} by a newer plan for the same wrapper (a wake after a sleep, or a rebind): takes no
         * further extra step, so a wrapper has at most one live plan in a tick.
         */
        boolean retired;

        Slot(TickingBlockEntity ticker, BlockEntity blockEntity, long pos, int startPhase) {
            this.ticker = ticker;
            this.blockEntity = blockEntity;
            this.pos = pos;
            this.clock = new TickerClock(startPhase);
        }

        @Override
        public String toString() {
            return "Slot[" + blockEntity + " @ " + BlockPos.of(pos) + ", " + clock + "]";
        }
    }
}
