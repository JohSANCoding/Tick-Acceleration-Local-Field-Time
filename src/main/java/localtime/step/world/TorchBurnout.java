package localtime.step.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import localtime.field.Field;
import localtime.step.block.BlockEntityStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedstoneTorchBlock;

/**
 * Unit W4c, rule S11: redstone torch burnout on a field's local time. Each field owner has its own "toggled too often"
 * list, kept apart from vanilla's level-wide list, with toggle times in that field's local steps. One per level, owned
 * by the level's {@link ScheduledTickStepper}, so it exists exactly while the level's field index is non-empty. Server
 * thread only.
 */
public final class TorchBurnout {
    /** S11: each field owner's redstone-torch toggles, in that field's local steps. Never saved. */
    private final HashMap<UUID, List<RedstoneTorchBlock.Toggle>> torchToggles = new HashMap<>();

    TorchBurnout() {
    }

    /** Called from {@link ScheduledTickStepper}'s begin, with the level's block-entity stepper (the field clocks). */
    void begin(BlockEntityStepper clocks) {
        if (!torchToggles.isEmpty()) {
            // S11: a field's local time restarts when its clock is dropped, so its torch list goes with it.
            torchToggles.keySet().removeIf(owner -> !clocks.fieldClocks().has(owner));
        }
    }

    /**
     * S11: the "toggled too often" list for a redstone torch at {@code pos}: one list per field owner, kept apart from
     * vanilla's level-wide list, with toggle times in that field's local steps; {@code null} (vanilla's list) outside
     * every field or without a stepper.
     */
    public static List<RedstoneTorchBlock.Toggle> torchToggles(Level level, BlockPos pos) {
        ScheduledTickStepper s = level instanceof ServerLevel sl ? ScheduledTickStepper.forLevel(sl) : null;
        Field f = s == null ? null : s.index().resolveBlock(pos.getX(), pos.getY(), pos.getZ());
        return f == null ? null : s.torches().torchToggles.computeIfAbsent(f.owner(), o -> new ArrayList<>());
    }

    /**
     * S11: the time a redstone torch at {@code pos} reads: inside a field, the field's local step being taken (steps
     * before this tick plus the current round); otherwise {@code vanilla}.
     */
    public static long torchTime(Level level, BlockPos pos, long vanilla) {
        ScheduledTickStepper s = level instanceof ServerLevel sl ? ScheduledTickStepper.forLevel(sl) : null;
        Field f = s == null ? null : s.index().resolveBlock(pos.getX(), pos.getY(), pos.getZ());
        if (f == null) {
            return vanilla;
        }
        int round = s.scheduler().isRunning() ? s.scheduler().currentRound() : 1;
        return s.clocks().fieldClocks().elapsedBefore(f.owner()) + round;
    }
}
